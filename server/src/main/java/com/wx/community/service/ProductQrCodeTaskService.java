package com.wx.community.service;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.Result;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.client.j2se.BufferedImageLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import com.wx.community.api.BusinessException;
import com.wx.community.data.MybatisDatabase;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executor;

@Service
public class ProductQrCodeTaskService {
    private static final Logger log = LoggerFactory.getLogger(ProductQrCodeTaskService.class);
    private static final long MAX_FILE_BYTES = 10L * 1024L * 1024L;
    private static final int MAX_FILES = 100;
    private static final int MAX_CODE_LENGTH = 500;

    private final MybatisDatabase db;
    private final Path uploadRoot;
    private final Executor executor;
    private final TransactionTemplate transactions;

    public ProductQrCodeTaskService(MybatisDatabase db,
                                    @Value("${app.upload-dir:./uploads}") String uploadDir,
                                    @Qualifier("qrTaskExecutor") Executor executor,
                                    PlatformTransactionManager transactionManager) throws IOException {
        this.db = db;
        this.uploadRoot = Path.of(uploadDir).toAbsolutePath().normalize().resolveSibling("coupon-qr-task-temp");
        Files.createDirectories(this.uploadRoot);
        this.executor = executor;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    public Map<String, Object> createTask(List<MultipartFile> files, Long productId, Long adminId) throws IOException {
        if (files == null || files.isEmpty()) {
            throw new BusinessException("EMPTY_QR_FILES", "请选择二维码图片");
        }
        if (files.size() > MAX_FILES) {
            throw new BusinessException("TOO_MANY_QR_FILES", "一次最多上传100张二维码图片");
        }
        validateProduct(productId);
        for (MultipartFile file : files) validateFile(file);

        LocalDateTime expireAt = LocalDateTime.now().plusHours(24);
        Long taskId = db.insert("insert into product_coupon_qr_tasks(product_id,admin_id,status,total_count,success_count,failed_count,created_at,expire_at) values(#{},#{},'PROCESSING',#{},0,0,now(),#{})", productId, adminId, files.size(), expireAt);
        Path taskDir = uploadRoot.resolve(String.valueOf(taskId));
        try {
            Files.createDirectories(taskDir);
            for (MultipartFile file : files) {
                String originalName = safeName(file.getOriginalFilename());
                Path target = taskDir.resolve(UUID.randomUUID() + extension(originalName));
                try (InputStream input = file.getInputStream()) {
                    Files.copy(input, target, StandardCopyOption.REPLACE_EXISTING);
                }
                db.insert("insert into product_coupon_qr_task_items(task_id,original_name,temp_path,status,created_at) values(#{},#{},#{},'PROCESSING',now())", taskId, originalName, target.toString());
            }
        } catch (Exception e) {
            deleteDirectory(taskDir);
            db.update("delete from product_coupon_qr_task_items where task_id=#{}", taskId);
            db.update("delete from product_coupon_qr_tasks where id=#{}", taskId);
            if (e instanceof IOException io) throw io;
            throw new IOException("二维码图片暂存失败", e);
        }

        try {
            executor.execute(() -> processTask(taskId));
        } catch (RuntimeException e) {
            markTaskFailed(taskId, "后台处理队列已满，请稍后重试");
            cleanupTaskFiles(taskId);
            throw new BusinessException("QR_TASK_BUSY", "二维码处理任务较多，请稍后重试");
        }
        return Map.of("taskId", taskId, "total", files.size(), "status", "PROCESSING");
    }

    public Map<String, Object> taskResult(Long taskId, Long adminId) {
        Map<String, Object> task;
        try {
            task = db.queryForMap("select id,product_id,admin_id,status,total_count,success_count,failed_count,created_at,completed_at,expire_at from product_coupon_qr_tasks where id=#{} and admin_id=#{}", taskId, adminId);
        } catch (org.springframework.dao.EmptyResultDataAccessException e) {
            throw new BusinessException("QR_TASK_NOT_FOUND", "二维码处理任务不存在或已过期");
        }
        List<Map<String, Object>> rows = db.queryForList("select id,original_name,status,code_value,error_message,created_at,completed_at from product_coupon_qr_task_items where task_id=#{} order by id", taskId);
        List<Map<String, Object>> items = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            Map<String, Object> item = new LinkedHashMap<>(row);
            item.put("id", value(row, "id", "id"));
            item.put("original_name", value(row, "original_name", "originalName"));
            item.put("status", value(row, "status", "status"));
            item.put("code_value", value(row, "code_value", "codeValue"));
            item.put("error_message", value(row, "error_message", "errorMessage"));
            item.put("created_at", value(row, "created_at", "createdAt"));
            item.put("completed_at", value(row, "completed_at", "completedAt"));
            items.add(item);
        }
        Map<String, Object> result = new LinkedHashMap<>(task);
        result.put("status", value(task, "status", "status"));
        result.put("total_count", value(task, "total_count", "totalCount"));
        result.put("success_count", value(task, "success_count", "successCount"));
        result.put("failed_count", value(task, "failed_count", "failedCount"));
        result.put("created_at", value(task, "created_at", "createdAt"));
        result.put("completed_at", value(task, "completed_at", "completedAt"));
        result.put("expire_at", value(task, "expire_at", "expireAt"));
        result.put("items", items);
        result.put("taskId", taskId);
        result.put("productId", value(task, "product_id", "productId"));
        result.put("done", !"PROCESSING".equals(value(task, "status", "status")));
        return result;
    }

    private void validateProduct(Long productId) {
        if (productId == null) return;
        try {
            Map<String, Object> product = db.queryForMap("select product_type from products where id=#{}", productId);
            if (!"METRO_COUPON".equals(String.valueOf(product.get("product_type")))) {
                throw new BusinessException("INVALID_PRODUCT_TYPE", "只有二维码券可以上传二维码图片");
            }
        } catch (org.springframework.dao.EmptyResultDataAccessException e) {
            throw new BusinessException("PRODUCT_NOT_FOUND", "商品不存在");
        }
    }

    private void validateFile(MultipartFile file) {
        if (file == null || file.isEmpty()) throw new BusinessException("INVALID_QR_FILE", "二维码图片不能为空");
        if (file.getSize() > MAX_FILE_BYTES) throw new BusinessException("QR_FILE_TOO_LARGE", "单张二维码图片不能超过10MB");
        String name = safeName(file.getOriginalFilename()).toLowerCase();
        String type = file.getContentType() == null ? "" : file.getContentType().toLowerCase();
        boolean image = type.startsWith("image/") || name.endsWith(".png") || name.endsWith(".jpg") || name.endsWith(".jpeg");
        if (!image || !(name.endsWith(".png") || name.endsWith(".jpg") || name.endsWith(".jpeg") || type.equals("image/png") || type.equals("image/jpeg"))) {
            throw new BusinessException("INVALID_QR_FILE", "仅支持PNG或JPG二维码图片");
        }
    }

    private void processTask(Long taskId) {
        Set<String> batchCodes = new HashSet<>();
        try {
            Map<String, Object> task = db.queryForMap("select id,product_id from product_coupon_qr_tasks where id=#{}", taskId);
            Long productId = asLong(value(task, "product_id", "productId"));
            List<Map<String, Object>> items = db.queryForList("select id,temp_path,original_name from product_coupon_qr_task_items where task_id=#{} and status='PROCESSING' order by id", taskId);
            for (Map<String, Object> item : items) processItem(taskId, productId, item, batchCodes);
            Map<String, Object> counts = db.queryForMap("select success_count,failed_count,total_count from product_coupon_qr_tasks where id=#{}", taskId);
            int success = number(value(counts, "success_count", "successCount"));
            int failed = number(value(counts, "failed_count", "failedCount"));
            String status = failed == 0 ? "COMPLETED" : success == 0 ? "FAILED" : "PARTIAL_FAILED";
            db.update("update product_coupon_qr_tasks set status=#{},completed_at=now() where id=#{}", status, taskId);
        } catch (Exception e) {
            log.error("二维码转码任务处理异常，taskId={}", taskId, e);
            markTaskFailed(taskId, "二维码处理失败，请重新上传");
            List<Map<String, Object>> pending = db.queryForList("select id,temp_path from product_coupon_qr_task_items where task_id=#{} and status='PROCESSING'", taskId);
            for (Map<String, Object> item : pending) {
                deletePath(value(item, "temp_path", "tempPath"));
                db.update("update product_coupon_qr_task_items set status='FAILED',error_message=#{},completed_at=now() where id=#{}", "二维码处理失败，请重新上传", value(item, "id", "id"));
            }
        } finally {
            cleanupTaskFiles(taskId);
        }
    }

    private void processItem(Long taskId, Long productId, Map<String, Object> item, Set<String> batchCodes) {
        Long itemId = asLong(value(item, "id", "id"));
        Object rawPath = value(item, "temp_path", "tempPath");
        String path = rawPath == null ? null : String.valueOf(rawPath);
        try {
            if (path == null || path.isBlank() || "null".equals(path)) {
                throw new IllegalStateException("二维码任务图片路径缺失，itemId=" + itemId);
            }
            String code = decode(Path.of(path)).trim();
            if (code.isBlank()) throw new IllegalArgumentException("二维码内容为空");
            if (code.length() > MAX_CODE_LENGTH) throw new IllegalArgumentException("二维码内容超过500个字符");
            if (!batchCodes.add(code)) throw new IllegalArgumentException("本批次二维码内容重复");
            transactions.executeWithoutResult(status -> {
                if (productId != null) {
                    try {
                        db.queryForMap("select id from products where id=#{} and product_type='METRO_COUPON' for update", productId);
                    } catch (org.springframework.dao.EmptyResultDataAccessException e) {
                        throw new IllegalArgumentException("商品不存在或已不是二维码券");
                    }
                    if (db.queryForObject("select count(*) from product_coupon_codes where product_id=#{} and code_value=#{}", Integer.class, productId, code) > 0) {
                        throw new IllegalArgumentException("商品中已存在该券码");
                    }
                    try {
                        db.update("insert into product_coupon_codes(product_id,code_value) values(#{},#{})", productId, code);
                    } catch (DuplicateKeyException e) {
                        throw new IllegalArgumentException("商品中已存在该券码");
                    }
                }
                db.update("update product_coupon_qr_task_items set status='SUCCESS',code_value=#{},temp_path=null,completed_at=now() where id=#{}", code, itemId);
                db.update("update product_coupon_qr_tasks set success_count=success_count+1 where id=#{}", taskId);
            });
        } catch (Exception e) {
            String message = e instanceof IllegalArgumentException ? e.getMessage() : "无法识别二维码";
            if (message == null || message.isBlank()) message = "无法识别二维码";
            String failure = message;
            transactions.executeWithoutResult(status -> {
                db.update("update product_coupon_qr_task_items set status='FAILED',error_message=#{},temp_path=null,completed_at=now() where id=#{}", failure, itemId);
                db.update("update product_coupon_qr_tasks set failed_count=failed_count+1 where id=#{}", taskId);
            });
        } finally {
            deletePath(path);
        }
    }

    String decode(Path path) throws Exception {
        BufferedImage image;
        try (InputStream input = Files.newInputStream(path); ImageInputStream imageInput = ImageIO.createImageInputStream(input)) {
            if (imageInput == null) throw new IllegalArgumentException("图片格式无法读取");
            var readers = ImageIO.getImageReaders(imageInput);
            if (!readers.hasNext()) throw new IllegalArgumentException("图片格式无法读取");
            ImageReader imageReader = readers.next();
            try {
                imageReader.setInput(imageInput, true, true);
                int width = imageReader.getWidth(0);
                int height = imageReader.getHeight(0);
                if ((long) width * height > 20_000_000L) throw new IllegalArgumentException("图片尺寸过大");
                image = imageReader.read(0);
            } finally {
                imageReader.dispose();
            }
        }
        if (image == null) throw new IllegalArgumentException("图片格式无法读取");
        var source = new BufferedImageLuminanceSource(image);
        var bitmap = new BinaryBitmap(new HybridBinarizer(source));
        MultiFormatReader reader = new MultiFormatReader();
        Map<DecodeHintType, Object> hints = new EnumMap<>(DecodeHintType.class);
        hints.put(DecodeHintType.POSSIBLE_FORMATS, List.of(BarcodeFormat.QR_CODE));
        hints.put(DecodeHintType.TRY_HARDER, Boolean.TRUE);
        Result result = reader.decode(bitmap, hints);
        return result.getText();
    }

    private void markTaskFailed(Long taskId, String reason) {
        transactions.executeWithoutResult(status -> {
            db.update("update product_coupon_qr_task_items set status='FAILED',error_message=#{},completed_at=now() where task_id=#{} and status='PROCESSING'", reason, taskId);
            db.update("update product_coupon_qr_tasks set status='FAILED',failed_count=total_count-success_count,completed_at=now() where id=#{}", taskId);
        });
    }

    private void cleanupTaskFiles(Long taskId) {
        List<Map<String, Object>> items = db.queryForList("select temp_path from product_coupon_qr_task_items where task_id=#{} and temp_path is not null", taskId);
        for (Map<String, Object> item : items) {
            Object tempPath = value(item, "temp_path", "tempPath");
            if (tempPath != null) deletePath(tempPath);
        }
        deleteDirectory(uploadRoot.resolve(String.valueOf(taskId)));
    }

    @Scheduled(fixedDelay = 60 * 60 * 1000L)
    public void cleanupExpiredTasks() {
        List<Map<String, Object>> tasks = db.queryForList("select id from product_coupon_qr_tasks where expire_at<now()", new Object[0]);
        for (Map<String, Object> task : tasks) {
            Long id = asLong(value(task, "id", "id"));
            if (id == null) continue;
            cleanupTaskFiles(id);
            db.update("delete from product_coupon_qr_task_items where task_id=#{}", id);
            db.update("delete from product_coupon_qr_tasks where id=#{}", id);
        }
    }

    @EventListener(ApplicationReadyEvent.class)
    public void recoverInterruptedTasks() {
        List<Map<String, Object>> tasks = db.queryForList("select id from product_coupon_qr_tasks where status='PROCESSING'", new Object[0]);
        for (Map<String, Object> task : tasks) {
            Long id = asLong(value(task, "id", "id"));
            if (id == null) continue;
            markTaskFailed(id, "服务重启，二维码处理任务已中断，请重新上传");
            cleanupTaskFiles(id);
        }
    }

    private int number(Object value) { return value instanceof Number n ? n.intValue() : Integer.parseInt(String.valueOf(value)); }
    private Object value(Map<String, Object> row, String snakeCase, String camelCase) {
        if (row == null) return null;
        Object value = row.get(snakeCase);
        return value != null || snakeCase.equals(camelCase) ? value : row.get(camelCase);
    }
    private Long asLong(Object value) { return value instanceof Number n ? n.longValue() : value == null ? null : Long.valueOf(String.valueOf(value)); }
    private String safeName(String name) { if (name == null || name.isBlank()) return "二维码图片"; String value = name.replace('\\', '/').replace("\0", ""); int slash = value.lastIndexOf('/'); value = slash >= 0 ? value.substring(slash + 1) : value; return value.isBlank() ? "二维码图片" : value.substring(0, Math.min(value.length(), 255)); }
    private String extension(String name) { int dot = name.lastIndexOf('.'); return dot >= 0 ? name.substring(dot).replaceAll("[^.A-Za-z0-9]", "") : ".img"; }
    private void deletePath(Object value) { if (value != null) try { Files.deleteIfExists(Path.of(String.valueOf(value))); } catch (IOException ignored) {} }
    private void deleteDirectory(Path dir) { if (!Files.exists(dir)) return; try (var stream = Files.walk(dir)) { stream.sorted(java.util.Comparator.reverseOrder()).forEach(path -> { try { Files.deleteIfExists(path); } catch (IOException ignored) {} }); } catch (IOException ignored) {} }
}
