package com.wx.community.service;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import com.google.zxing.qrcode.QRCodeWriter;
import com.wx.community.data.MybatisDatabase;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.Executor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ProductQrCodeTaskServiceTest {
    @TempDir Path tempDir;

    @Test
    void decodesQrCodeWithoutChangingItsContent() throws Exception {
        Path image = tempDir.resolve("valid.png");
        MatrixToImageWriter.writeToPath(new QRCodeWriter().encode(" coupon-key-001 ", BarcodeFormat.QR_CODE, 360, 360), "PNG", image);

        ProductQrCodeTaskService service = service();

        assertEquals(" coupon-key-001 ", service.decode(image));
    }

    @Test
    void rejectsImageWithoutQrCode() throws Exception {
        Path image = tempDir.resolve("plain.png");
        ImageIO.write(new BufferedImage(320, 240, BufferedImage.TYPE_INT_RGB), "PNG", image.toFile());

        assertThrows(Exception.class, () -> service().decode(image));
    }

    @Test
    void processesTaskWhenMybatisReturnsCamelCaseMapKeys() throws Exception {
        MybatisDatabase db = mock(MybatisDatabase.class);
        PlatformTransactionManager transactionManager = mock(PlatformTransactionManager.class);
        when(transactionManager.getTransaction(any(TransactionDefinition.class))).thenReturn(new SimpleTransactionStatus());

        Path image = tempDir.resolve("task.png");
        MatrixToImageWriter.writeToPath(new QRCodeWriter().encode("coupon-001", BarcodeFormat.QR_CODE, 360, 360), "PNG", image);
        Map<String, Object> task = new HashMap<>();
        task.put("id", 3L);
        task.put("productId", null);
        Map<String, Object> item = Map.of("id", 7L, "tempPath", image.toString(), "originalName", "task.png");
        Map<String, Object> counts = Map.of("successCount", 1, "failedCount", 0, "totalCount", 1);
        when(db.queryForMap("select id,product_id from product_coupon_qr_tasks where id=#{}", 3L)).thenReturn(task);
        when(db.queryForList("select id,temp_path,original_name from product_coupon_qr_task_items where task_id=#{} and status='PROCESSING' order by id", 3L)).thenReturn(List.of(item));
        when(db.queryForMap("select success_count,failed_count,total_count from product_coupon_qr_tasks where id=#{}", 3L)).thenReturn(counts);
        when(db.queryForList("select temp_path from product_coupon_qr_task_items where task_id=#{}", 3L)).thenReturn(List.of(Map.of("tempPath", image.toString())));

        ProductQrCodeTaskService service = new ProductQrCodeTaskService(db, tempDir.toString(), Runnable::run, transactionManager);
        Method processTask = ProductQrCodeTaskService.class.getDeclaredMethod("processTask", Long.class);
        processTask.setAccessible(true);
        processTask.invoke(service, 3L);

        verify(db).update("update product_coupon_qr_task_items set status='SUCCESS',code_value=#{},temp_path=null,completed_at=now() where id=#{}", "coupon-001", 7L);
        verify(db).update("update product_coupon_qr_tasks set status=#{},completed_at=now() where id=#{}", "COMPLETED", 3L);
    }

    @Test
    void cleanupExpiredTasksIgnoresNullRowsAndNullTempPaths() throws Exception {
        MybatisDatabase db = mock(MybatisDatabase.class);
        Path tempFile = tempDir.resolve("expired.png");
        Files.writeString(tempFile, "temporary");
        Map<String, Object> expiredTask = Map.of("id", 42L);
        Map<String, Object> nullPath = new HashMap<>();
        nullPath.put("tempPath", null);
        when(db.queryForList("select id from product_coupon_qr_tasks where expire_at<now()", new Object[0]))
                .thenReturn(Arrays.asList(null, expiredTask));
        when(db.queryForList("select temp_path from product_coupon_qr_task_items where task_id=#{} and temp_path is not null", 42L))
                .thenReturn(Arrays.asList(null, nullPath, Map.of("tempPath", tempFile.toString())));

        ProductQrCodeTaskService service = new ProductQrCodeTaskService(
                db, tempDir.toString(), Runnable::run, mock(PlatformTransactionManager.class));

        service.cleanupExpiredTasks();

        assertEquals(false, Files.exists(tempFile));
        verify(db).update("delete from product_coupon_qr_task_items where task_id=#{}", 42L);
        verify(db).update("delete from product_coupon_qr_tasks where id=#{}", 42L);
    }

    private ProductQrCodeTaskService service() throws Exception {
        Executor direct = Runnable::run;
        return new ProductQrCodeTaskService(mock(MybatisDatabase.class), tempDir.toString(), direct, mock(PlatformTransactionManager.class));
    }
}
