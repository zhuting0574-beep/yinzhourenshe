package com.wx.community.controller;
import com.fasterxml.jackson.core.type.TypeReference; import com.fasterxml.jackson.databind.ObjectMapper;
import com.wx.community.api.*; import com.wx.community.service.ImageCompressionService; import com.wx.community.service.LabeledQrImageRenderer; import com.wx.community.service.PlatformService;
import org.springframework.beans.factory.annotation.Value; import org.springframework.core.io.*; import org.springframework.http.*; import com.wx.community.data.MybatisDatabase; import org.springframework.web.bind.annotation.*; import org.springframework.web.multipart.MultipartFile;
import org.springframework.transaction.annotation.Transactional;
import java.io.*; import java.nio.file.*; import java.util.*;
@RestController @RequestMapping("/api/admin") public class AssetController {
 private final Path root; private final String base; private final MybatisDatabase db; private final PlatformService platform; private final ImageCompressionService imageCompression; private final LabeledQrImageRenderer qrImages; private final ObjectMapper json;
 public AssetController(@Value("${app.upload-dir:./uploads}")String root,@Value("${app.public-base-url:http://localhost:8081}")String base,MybatisDatabase db,PlatformService platform,ImageCompressionService imageCompression,LabeledQrImageRenderer qrImages,ObjectMapper json)throws IOException{this.root=Path.of(root).toAbsolutePath().normalize();this.base=base;this.db=db;this.platform=platform;this.imageCompression=imageCompression;this.qrImages=qrImages;this.json=json;Files.createDirectories(this.root);}
 @PostMapping(value="/uploads",consumes=MediaType.MULTIPART_FORM_DATA_VALUE) public ApiResponse<?> upload(@RequestPart("file")MultipartFile file,@RequestParam(defaultValue="standard")String purpose)throws IOException{
  if(file.isEmpty())throw new BusinessException("EMPTY_FILE","请选择文件");
  byte[] originalBytes=file.getBytes();
  ImageCompressionService.ProcessedImage processed="activity-detail".equals(purpose)?imageCompression.processDetail(originalBytes,file.getContentType()):imageCompression.process(originalBytes,file.getContentType());
  String extension=processed.compressed()?"."+processed.extension():originalExtension(file.getOriginalFilename());
  String key=UUID.randomUUID()+extension;
  Path target=root.resolve(key);
  Files.write(target,processed.bytes(),StandardOpenOption.CREATE_NEW);
  String url=base+"/uploads/"+key;
  db.update("insert into file_assets(original_name,storage_key,public_url,content_type,size_bytes) values(#{},#{},#{},#{},#{})",file.getOriginalFilename(),key,url,processed.contentType(),processed.bytes().length);
  Map<String,Object> response=new LinkedHashMap<>();
  response.put("url",url); response.put("name",file.getOriginalFilename());
  response.put("compressed",processed.compressed()); response.put("originalSize",(long)originalBytes.length); response.put("sizeBytes",(long)processed.bytes().length);
  return ApiResponse.ok(response);
 }
 private String originalExtension(String filename){
  if(filename==null)return "";
  int dot=filename.lastIndexOf('.');
  if(dot<0||dot==filename.length()-1)return "";
  String extension=filename.substring(dot).replaceAll("[^.A-Za-z0-9]","");
  return extension.length()>1?extension:"";
 }
 @GetMapping(value="/activities/{id}/qr.png",produces=MediaType.IMAGE_PNG_VALUE) public byte[] qr(@PathVariable Long id)throws Exception{String token=platform.qrToken(id);String title=activityTitle(id);return qrImages.render(token,title+" · 核销码");}
 private String activityTitle(Long id){try{String title=db.queryForObject("select title from activities where id=#{}",String.class,id);return title==null||title.isBlank()?"活动":title.trim();}catch(org.springframework.dao.EmptyResultDataAccessException e){throw new BusinessException("NOT_FOUND","活动不存在");}}
 @GetMapping("/products/coupon-codes/template") public ResponseEntity<byte[]> couponTemplate()throws IOException{try(var book=new org.apache.poi.xssf.usermodel.XSSFWorkbook()){var sheet=book.createSheet("券码导入");sheet.createRow(0).createCell(0).setCellValue("说明：每行填写一个券码，不能为空或重复；条形码券仅支持1-80位可打印字母、数字或符号；请从第4行开始填写。");sheet.addMergedRegion(new org.apache.poi.ss.util.CellRangeAddress(0,0,0,3));sheet.createRow(2).createCell(0).setCellValue("券码编号");sheet.setColumnWidth(0,50*256);var textStyle=book.createCellStyle();textStyle.setDataFormat(book.createDataFormat().getFormat("@"));sheet.setDefaultColumnStyle(0,textStyle);return excelResponse(book,"券码导入模板.xlsx");}}
 @PostMapping(value="/products/coupon-codes/parse",consumes=MediaType.MULTIPART_FORM_DATA_VALUE) public ApiResponse<?> parseCouponFile(@RequestPart("file")MultipartFile file,@RequestParam(defaultValue="")String productType)throws IOException{List<String> codes=parseCouponCodes(file);validateCouponCodes(productType,codes);return ApiResponse.ok(Map.of("codes",codes));}
 @PostMapping(value="/products/{id}/coupon-codes/import",consumes=MediaType.MULTIPART_FORM_DATA_VALUE) @Transactional public ApiResponse<?> importCouponCodes(@PathVariable Long id,@RequestPart("file")MultipartFile file)throws IOException{Map<String,Object> product;try{product=db.queryForMap("select product_type from products where id=#{} for update",id);}catch(org.springframework.dao.EmptyResultDataAccessException e){throw new BusinessException("NOT_FOUND","商品不存在");}String type=String.valueOf(product.get("product_type"));if("PHYSICAL".equals(type))throw new BusinessException("INVALID_PRODUCT_TYPE","实体商品不使用券码");List<String> codes=parseCouponCodes(file);validateCouponCodes(type,codes);for(String code:codes)if(db.queryForObject("select count(*) from product_coupon_codes where product_id=#{} and code_value=#{}",Integer.class,id,code)>0)throw new BusinessException("DUPLICATE_COUPON_CODE","券码已存在："+code);for(String code:codes)db.update("insert into product_coupon_codes(product_id,code_value) values(#{},#{})",id,code);return ApiResponse.ok(Map.of("added",codes.size()));}
 @GetMapping("/questionnaires/questions/template")
 public ResponseEntity<byte[]> questionTemplate()throws IOException{
  try(var book=new org.apache.poi.xssf.usermodel.XSSFWorkbook()){
   var sheet=book.createSheet("问卷题目导入");
   sheet.createRow(0).createCell(0).setCellValue("规则：类型仅可选择“单选”、“多选”、“文本”；单选/多选至少填写2个不重复选项；文本题的选项和“允许其他”必须留空/选择否；需要“其他”输入时在“允许其他”列选择“是”，系统会自动添加“其他”选项；请从第4行开始填写。");
   sheet.addMergedRegion(new org.apache.poi.ss.util.CellRangeAddress(0,0,0,10));
   var header=sheet.createRow(2);
   String[] values={"类型","题目内容","选项1","选项2","选项3","选项4","选项5","选项6","选项7","选项8","允许其他"};
   for(int i=0;i<values.length;i++){
    header.createCell(i).setCellValue(values[i]);
    sheet.setColumnWidth(i,(i==1?40:18)*256);
   }
   var helper=sheet.getDataValidationHelper();
   var constraint=helper.createExplicitListConstraint(new String[]{"单选","多选","文本"});
   var range=new org.apache.poi.ss.util.CellRangeAddressList(3,502,0,0);
   var validation=helper.createValidation(constraint,range);
   validation.setShowErrorBox(true);
   validation.createErrorBox("类型错误","请选择单选、多选或文本");
   validation.setShowPromptBox(true);
   validation.createPromptBox("题目类型","请选择单选、多选或文本");
   // XSSF maps this flag inversely to OOXML showDropDown; true keeps the list arrow visible.
   validation.setSuppressDropDownArrow(true);
   sheet.addValidationData(validation);
   var otherConstraint=helper.createExplicitListConstraint(new String[]{"是","否"});
   var otherRange=new org.apache.poi.ss.util.CellRangeAddressList(3,502,10,10);
   var otherValidation=helper.createValidation(otherConstraint,otherRange);
   otherValidation.setShowErrorBox(true);
   otherValidation.createErrorBox("允许其他","请选择是或否");
   otherValidation.setShowPromptBox(true);
   otherValidation.createPromptBox("允许其他","选择是后，系统自动添加“其他”选项和文本输入框");
   otherValidation.setSuppressDropDownArrow(true);
   sheet.addValidationData(otherValidation);
   return excelResponse(book,"问卷题目导入模板.xlsx");
  }
 }
 @PostMapping(value="/questionnaires/questions/import",consumes=MediaType.MULTIPART_FORM_DATA_VALUE) public ApiResponse<?> importQuestions(@RequestPart("file")MultipartFile file)throws IOException{List<Map<String,Object>> questions=parseQuestions(file);for(Map<String,Object> question:questions)if(Boolean.TRUE.equals(question.get("allowOther"))&&question.get("options") instanceof List<?> rawOptions){@SuppressWarnings("unchecked") List<Object> options=(List<Object>)rawOptions;if(!options.contains("其他"))options.add("其他");}return ApiResponse.ok(Map.of("questions",questions));}
 private List<String> parseCouponCodes(MultipartFile file)throws IOException{try(var book=new org.apache.poi.xssf.usermodel.XSSFWorkbook(file.getInputStream())){var sheet=book.getSheetAt(0);List<String> codes=new ArrayList<>();Set<String> unique=new LinkedHashSet<>();boolean header=false;for(var row:sheet){String value=cell(row.getCell(0));if(!header){if("券码编号".equals(value))header=true;continue;}if(value.isBlank()){if(!rowBlank(row))throw new BusinessException("INVALID_COUPON_FILE","Excel第"+(row.getRowNum()+1)+"行券码为空");continue;}if(value.length()>500)throw new BusinessException("INVALID_COUPON_FILE","Excel第"+(row.getRowNum()+1)+"行券码超过500个字符");if(!unique.add(value))throw new BusinessException("INVALID_COUPON_FILE","Excel第"+(row.getRowNum()+1)+"行券码重复");codes.add(value);}if(!header)throw new BusinessException("INVALID_COUPON_FILE","未找到“券码编号”表头，请使用下载的模板");if(codes.isEmpty())throw new BusinessException("INVALID_COUPON_FILE","导入文件中没有券码");if(codes.size()>5000)throw new BusinessException("INVALID_COUPON_FILE","一次最多导入5000个券码");return codes;}catch(BusinessException e){throw e;}catch(Exception e){throw new BusinessException("INVALID_COUPON_FILE","Excel文件无法读取，请使用.xlsx模板");}}
 private void validateCouponCodes(String productType,List<String> codes){if(!"BARCODE_COUPON".equalsIgnoreCase(productType))return;for(String code:codes)if(!code.matches("[\\x20-\\x7E]{1,80}"))throw new BusinessException("INVALID_BARCODE_CODE","条形码内容必须为1-80位可打印字母、数字或符号："+code);}
 private List<Map<String,Object>> parseQuestions(MultipartFile file)throws IOException{try(var book=new org.apache.poi.xssf.usermodel.XSSFWorkbook(file.getInputStream())){var sheet=book.getSheetAt(0);List<Map<String,Object>> questions=new ArrayList<>();boolean header=false;for(var row:sheet){String type=cell(row.getCell(0)),title=cell(row.getCell(1));if(!header){if("类型".equals(type)&&"题目内容".equals(title))header=true;continue;}if(rowBlank(row))continue;int line=row.getRowNum()+1;if(title.isBlank())throw new BusinessException("INVALID_QUESTION_FILE","Excel第"+line+"行题目内容为空");String normalized=switch(type){case "单选"->"SINGLE";case "多选"->"MULTIPLE";case "文本"->"TEXT";default->throw new BusinessException("INVALID_QUESTION_FILE","Excel第"+line+"行类型必须是单选、多选或文本");};List<String> options=new ArrayList<>();Set<String> unique=new HashSet<>();for(int i=2;i<Math.min(10,Math.max(10,row.getLastCellNum()-1));i++){String option=cell(row.getCell(i));if(option.isBlank())continue;if(!unique.add(option))throw new BusinessException("INVALID_QUESTION_FILE","Excel第"+line+"行存在重复选项："+option);options.add(option);}String other=cell(row.getCell(10));boolean allowOther="是".equalsIgnoreCase(other)||"true".equalsIgnoreCase(other);if(!other.isBlank()&&!allowOther&&!"否".equalsIgnoreCase(other)&&!"false".equalsIgnoreCase(other))throw new BusinessException("INVALID_QUESTION_FILE","Excel第"+line+"行允许其他只能填写是或否");if("TEXT".equals(normalized)&&(!options.isEmpty()||allowOther))throw new BusinessException("INVALID_QUESTION_FILE","Excel第"+line+"行文本题不能填写选项或其他");if(!"TEXT".equals(normalized)&&options.size()<2)throw new BusinessException("INVALID_QUESTION_FILE","Excel第"+line+"行选择题至少需要2个选项");Map<String,Object> question=new LinkedHashMap<>();question.put("questionType",normalized);question.put("title",title);question.put("options",options);question.put("required",true);question.put("allowOther",allowOther);questions.add(question);}if(!header)throw new BusinessException("INVALID_QUESTION_FILE","未找到问卷题目表头，请使用下载的模板");if(questions.isEmpty())throw new BusinessException("INVALID_QUESTION_FILE","导入文件中没有题目");if(questions.size()>500)throw new BusinessException("INVALID_QUESTION_FILE","一次最多导入500道题目");return questions;}catch(BusinessException e){throw e;}catch(Exception e){throw new BusinessException("INVALID_QUESTION_FILE","Excel文件无法读取，请使用.xlsx模板");}}
 private String cell(org.apache.poi.ss.usermodel.Cell cell){if(cell==null)return "";return new org.apache.poi.ss.usermodel.DataFormatter().formatCellValue(cell).trim();}
 private boolean rowBlank(org.apache.poi.ss.usermodel.Row row){if(row==null)return true;for(int i=0;i<row.getLastCellNum();i++)if(!cell(row.getCell(i)).isBlank())return false;return true;}
 private ResponseEntity<byte[]> excelResponse(org.apache.poi.xssf.usermodel.XSSFWorkbook book,String filename)throws IOException{ByteArrayOutputStream out=new ByteArrayOutputStream();book.write(out);return ResponseEntity.ok().contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")).header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename*=UTF-8''"+java.net.URLEncoder.encode(filename,java.nio.charset.StandardCharsets.UTF_8).replace("+","%20")).body(out.toByteArray());}
 @GetMapping("/exports/questionnaires/{id}") public ResponseEntity<byte[]> exportQuestionnaire(@PathVariable Long id)throws IOException{
  Map<String,Object> questionnaire;
  try{questionnaire=db.queryForMap("select id,name from questionnaires where id=#{}",id);}catch(org.springframework.dao.EmptyResultDataAccessException e){throw new BusinessException("NOT_FOUND","问卷不存在");}
  List<Map<String,Object>> questions=db.queryForList("select id,title,question_type,options_json,allow_other,deleted_at from questionnaire_questions where questionnaire_id=#{} order by sort_order,id",id);
  List<Map<String,Object>> responses=db.queryForList("select r.id,r.submitted_at,r.answers_json,u.nickname,u.phone from questionnaire_responses r left join users u on u.id=r.user_id where r.questionnaire_id=#{} order by r.submitted_at desc",id);
  List<Map<String,Object>> answers=responses.stream().map(row->{Map<String,Object> copy=new LinkedHashMap<>(row);copy.put("parsed_answers",parseAnswers(row.get("answers_json")));return copy;}).toList();
  org.apache.poi.xssf.usermodel.XSSFWorkbook book=new org.apache.poi.xssf.usermodel.XSSFWorkbook();
  try{
   var summary=book.createSheet("统计汇总");
   writeRow(summary,0,List.of("题目","题型","选项","回答数","比例","状态"));
   int rowIndex=1;
   for(Map<String,Object> question:questions){
    String type=String.valueOf(question.getOrDefault("question_type",""));
    List<String> options=questionOptions(question.get("options_json"));
    if(Boolean.TRUE.equals(question.get("allow_other"))&&!options.contains("其他"))options.add("其他");
    if("TEXT".equalsIgnoreCase(type)||options.isEmpty()){
     int answered=0;for(Map<String,Object> response:answers)if(!answerValues(((Map<?,?>)response.get("parsed_answers")).get(String.valueOf(question.get("id")))).isEmpty())answered++;
     writeRow(summary,rowIndex++,List.of(String.valueOf(question.getOrDefault("title","")),type,"",String.valueOf(answered),"",question.get("deleted_at") == null ? "" : "已删除"));
    }else{
     int denominator=0;for(Map<String,Object> response:answers)if(!answerValues(((Map<?,?>)response.get("parsed_answers")).get(String.valueOf(question.get("id")))).isEmpty())denominator++;
     for(String option:options){int count=0;for(Map<String,Object> response:answers){List<String> selected=answerValues(((Map<?,?>)response.get("parsed_answers")).get(String.valueOf(question.get("id"))));if(selected.contains(option))count++;}String ratio=denominator==0?"0%":String.format(Locale.ROOT,"%.2f%%",count*100.0/denominator);writeRow(summary,rowIndex++,List.of(String.valueOf(question.getOrDefault("title","")),type,option,String.valueOf(count),ratio,question.get("deleted_at") == null ? "" : "已删除"));}
    }
   }
   var detail=book.createSheet("答卷明细");
   List<String> detailHeaders=new ArrayList<>(List.of("提交时间","用户昵称","手机号"));for(Map<String,Object> question:questions)detailHeaders.add(String.valueOf(question.getOrDefault("title","")));writeRow(detail,0,detailHeaders);
   for(int i=0;i<answers.size();i++){Map<String,Object> response=answers.get(i);List<String> values=new ArrayList<>();values.add(String.valueOf(response.getOrDefault("submitted_at","")));values.add(String.valueOf(response.getOrDefault("nickname","")));values.add(String.valueOf(response.getOrDefault("phone","")));Map<?,?> parsed=(Map<?,?>)response.get("parsed_answers");for(Map<String,Object> question:questions)values.add(String.join("、",answerDisplayValues(parsed.get(String.valueOf(question.get("id"))))));writeRow(detail,i+1,values);}
   for(var sheet:List.of(summary,detail)){sheet.createFreezePane(0,1);for(int i=0;i<sheet.getRow(0).getLastCellNum();i++)sheet.autoSizeColumn(i);}
   ByteArrayOutputStream out=new ByteArrayOutputStream();book.write(out);String filename="questionnaire-"+id+"-statistics.xlsx";return ResponseEntity.ok().contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")).header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename="+filename).body(out.toByteArray());
  }finally{book.close();}
 }
 private void writeRow(org.apache.poi.ss.usermodel.Sheet sheet,int index,List<String> values){var row=sheet.createRow(index);for(int i=0;i<values.size();i++)row.createCell(i).setCellValue(values.get(i)==null?"":values.get(i));}
 @GetMapping("/exports/users") public ResponseEntity<byte[]> exportUsers(@RequestParam(defaultValue="")String phone,@RequestParam(defaultValue="")String createdStart,@RequestParam(defaultValue="")String createdEnd)throws IOException{String p=phone.trim(),start=createdStart.trim(),end=createdEnd.trim();List<String> clauses=new ArrayList<>();List<Object> args=new ArrayList<>();if(!p.isBlank()){clauses.add("coalesce(phone,'') like #{}");args.add("%"+p+"%");}if(!start.isBlank()){clauses.add("created_at>=#{}");args.add(java.sql.Timestamp.valueOf(java.time.LocalDate.parse(start).atStartOfDay()));}if(!end.isBlank()){clauses.add("created_at<#{}");args.add(java.sql.Timestamp.valueOf(java.time.LocalDate.parse(end).plusDays(1).atStartOfDay()));}String where=clauses.isEmpty()?"":" where "+String.join(" and ",clauses);List<Map<String,Object>> rows=db.queryForList("select real_name,nickname,gender,phone,points,status,created_at,graduation_school,major_direction from users"+where+" order by created_at desc",args.toArray());return workbook("users",List.of("姓名","昵称","性别","手机号","积分","状态","注册时间","学校","专业"),rows,List.of("real_name","nickname","gender","phone","points","status","created_at","graduation_school","major_direction"));}
 @GetMapping("/exports/users/selected") public ResponseEntity<byte[]> exportSelectedUsers(@RequestParam List<Long> ids)throws IOException{if(ids==null||ids.isEmpty()||ids.size()>1000)throw new BusinessException("INVALID_USER_IDS","请选择1到1000个用户");String ph=db.bindings(ids.size());List<Map<String,Object>> rows=db.queryForList("select real_name,nickname,gender,phone,points,status,created_at,graduation_school,major_direction from users where id in ("+ph+") order by id desc",ids.toArray());return workbook("users-selected",List.of("姓名","昵称","性别","手机号","积分","状态","注册时间","学校","专业"),rows,List.of("real_name","nickname","gender","phone","points","status","created_at","graduation_school","major_direction"));}
 @GetMapping("/activities/{id}/participants/export") public ResponseEntity<byte[]> exportActivityParticipants(@PathVariable Long id)throws IOException{
  Map<String,Object> activity;
  try{activity=db.queryForMap("select title from activities where id=#{}",id);}catch(org.springframework.dao.EmptyResultDataAccessException e){throw new BusinessException("NOT_FOUND","活动不存在");}
  String activityName=String.valueOf(activity.getOrDefault("title","活动参与人"));
  List<Map<String,Object>> rows=db.queryForList("select u.real_name,u.gender,timestampdiff(year,u.birth_date,curdate()) age,u.graduation_school,u.major_direction,coalesce(p.registration_phone,u.phone) registration_phone,case when p.status='CHECKED_IN' or p.checked_in_at is not null then '是' else '否' end checked_in from activity_participations p join users u on u.id=p.user_id where p.activity_id=#{} order by p.registered_at",id);
  return workbook(activityName,List.of("姓名","性别","年龄","学校","专业","报名活动电话","是否签到"),rows,List.of("real_name","gender","age","graduation_school","major_direction","registration_phone","checked_in"));
 }
 private ResponseEntity<byte[]> workbook(String name,List<String> headers,List<Map<String,Object>> rows,List<String> keys)throws IOException{org.apache.poi.xssf.usermodel.XSSFWorkbook book=new org.apache.poi.xssf.usermodel.XSSFWorkbook();try{var sheet=book.createSheet(safeSheetName(name));writeRow(sheet,0,headers);for(int i=0;i<rows.size();i++){List<String> values=new ArrayList<>();for(String key:keys){Object value=rows.get(i).get(key);values.add(value==null?"":String.valueOf(value));}writeRow(sheet,i+1,values);}for(int i=0;i<headers.size();i++)sheet.autoSizeColumn(i);ByteArrayOutputStream out=new ByteArrayOutputStream();book.write(out);String filename=safeFileName(name)+".xlsx";return ResponseEntity.ok().contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")).header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename*=UTF-8''"+java.net.URLEncoder.encode(filename,java.nio.charset.StandardCharsets.UTF_8).replace("+","%20")).body(out.toByteArray());}finally{book.close();}}
 private String safeFileName(String value){String name=String.valueOf(value==null?"活动参与人":value).replaceAll("[\\\\/:*?\"<>|\\r\\n]","_").trim();return name.isBlank()?"活动参与人":name;}
 private String safeSheetName(String value){String name=safeFileName(value);return name.length()>31?name.substring(0,31):name;}
 private List<String> questionOptions(Object raw){if(raw==null)return List.of();try{List<Object> values=json.readValue(String.valueOf(raw),new TypeReference<List<Object>>(){});return values.stream().map(String::valueOf).toList();}catch(Exception ignored){return List.of();}}
 private Map<String,Object> parseAnswers(Object raw){if(raw==null)return Map.of();try{return json.readValue(String.valueOf(raw),new TypeReference<Map<String,Object>>(){});}catch(Exception ignored){return Map.of();}}
 private List<String> answerValues(Object raw){if(raw==null)return List.of();if(raw instanceof Map<?,?> answer)return answerValues(answer.get("value"));if(raw instanceof Collection<?> c)return c.stream().filter(Objects::nonNull).map(String::valueOf).filter(s->!s.isBlank()&&!"null".equalsIgnoreCase(s)).toList();String text=String.valueOf(raw);return text.isBlank()||"null".equalsIgnoreCase(text)?List.of():List.of(text);}
 private List<String> answerDisplayValues(Object raw){if(!(raw instanceof Map<?,?> answer))return answerValues(raw);List<String> values=new ArrayList<>(answerValues(answer.get("value")));String other=answer.get("otherText")==null?"":String.valueOf(answer.get("otherText")).trim();if(!other.isBlank())values.add("其他："+other);return values;}
 @GetMapping("/exports/{resource}") public ResponseEntity<byte[]> export(@PathVariable String resource)throws Exception{List<Map<String,Object>> rows=switch(resource){case "participants"->db.queryForList("select p.*,u.nickname,u.phone,a.title activity_title from activity_participations p join users u on u.id=p.user_id join activities a on a.id=p.activity_id order by p.registered_at desc");case "responses"->db.queryForList("select r.*,u.nickname,u.phone,q.name questionnaire_name from questionnaire_responses r join users u on u.id=r.user_id join questionnaires q on q.id=r.questionnaire_id order by r.submitted_at desc");default->db.queryForList("select l.*,u.nickname,u.phone from point_logs l join users u on u.id=l.user_id order by l.created_at desc");};org.apache.poi.xssf.usermodel.XSSFWorkbook book=new org.apache.poi.xssf.usermodel.XSSFWorkbook();var sheet=book.createSheet(resource);if(!rows.isEmpty()){List<String>keys=new ArrayList<>(rows.get(0).keySet());var head=sheet.createRow(0);for(int i=0;i<keys.size();i++)head.createCell(i).setCellValue(keys.get(i));for(int r=0;r<rows.size();r++){var row=sheet.createRow(r+1);for(int i=0;i<keys.size();i++)row.createCell(i).setCellValue(String.valueOf(rows.get(r).getOrDefault(keys.get(i),"")));}}ByteArrayOutputStream out=new ByteArrayOutputStream();book.write(out);book.close();return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename="+resource+".xlsx").body(out.toByteArray());}
}
