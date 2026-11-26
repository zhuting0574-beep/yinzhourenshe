package com.wx.community.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wx.community.service.ImageCompressionService;
import com.wx.community.service.LabeledQrImageRenderer;
import com.wx.community.service.PlatformService;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.mock.web.MockMultipartFile;
import com.wx.community.data.MybatisDatabase;

import java.io.ByteArrayInputStream;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AssetControllerQuestionnaireExportTest {
 @TempDir Path tempDir;

 @Test void questionTemplateProvidesTypeDropdownFromFourthRow() throws Exception{
  AssetController controller=new AssetController(tempDir.toString(),"http://localhost",mock(MybatisDatabase.class),mock(PlatformService.class),mock(ImageCompressionService.class),new LabeledQrImageRenderer(),new ObjectMapper());

  var response=controller.questionTemplate();

  assertEquals(200,response.getStatusCode().value());
  try(XSSFWorkbook workbook=new XSSFWorkbook(new ByteArrayInputStream(response.getBody()))){
   var sheet=workbook.getSheet("问卷题目导入");
   assertNotNull(sheet);
   assertEquals(2,sheet.getDataValidations().size());
   var validation=sheet.getDataValidations().get(0);
   assertArrayEquals(new String[]{"单选","多选","文本"},validation.getValidationConstraint().getExplicitListValues());
   assertEquals("A4:A503",validation.getRegions().getCellRangeAddresses()[0].formatAsString());
   assertTrue(validation.getShowErrorBox());
   assertTrue(validation.getSuppressDropDownArrow());
   var allowOther=sheet.getDataValidations().get(1);
   assertArrayEquals(new String[]{"是","否"},allowOther.getValidationConstraint().getExplicitListValues());
   assertEquals("K4:K503",allowOther.getRegions().getCellRangeAddresses()[0].formatAsString());
  }
 }

 @Test void importingQuestionWithAllowOtherPreservesFlagAndAddsOtherOption() throws Exception{
  byte[] bytes;
  try(XSSFWorkbook workbook=new XSSFWorkbook()){
   var sheet=workbook.createSheet("问卷题目导入");
   var header=sheet.createRow(2);
   String[] columns={"类型","题目内容","选项1","选项2","选项3","选项4","选项5","选项6","选项7","选项8","允许其他"};
   for(int i=0;i<columns.length;i++)header.createCell(i).setCellValue(columns[i]);
   var row=sheet.createRow(3);
   row.createCell(0).setCellValue("单选");
   row.createCell(1).setCellValue("你的意见");
   row.createCell(2).setCellValue("满意");
   row.createCell(3).setCellValue("不满意");
   row.createCell(10).setCellValue("是");
   try(var output=new java.io.ByteArrayOutputStream()){
    workbook.write(output);
    bytes=output.toByteArray();
   }
  }
  AssetController controller=new AssetController(tempDir.toString(),"http://localhost",mock(MybatisDatabase.class),mock(PlatformService.class),mock(ImageCompressionService.class),new LabeledQrImageRenderer(),new ObjectMapper());

  var response=controller.importQuestions(new MockMultipartFile("file","questions.xlsx","application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",bytes));

  assertTrue(response.success());
  @SuppressWarnings("unchecked") Map<String,Object> data=(Map<String,Object>)response.data();
  @SuppressWarnings("unchecked") List<Map<String,Object>> questions=(List<Map<String,Object>>)data.get("questions");
  assertEquals(true,questions.get(0).get("allowOther"));
  assertEquals(List.of("满意","不满意","其他"),questions.get(0).get("options"));
 }

 @Test void exportsQuestionnaireSummaryAndResponseDetails() throws Exception{
  MybatisDatabase db=mock(MybatisDatabase.class);
  when(db.queryForMap(anyString(),any(Object[].class))).thenReturn(Map.of("id",4L,"name","社区问卷"));
  when(db.queryForList(contains("questionnaire_questions"),any(Object[].class))).thenReturn(List.of(
    Map.of("id",1L,"title","满意度","question_type","SINGLE","options_json","[\"好\",\"一般\"]")));
  when(db.queryForList(contains("questionnaire_responses"),any(Object[].class))).thenReturn(List.of(
    Map.of("id",10L,"submitted_at",Timestamp.valueOf(LocalDateTime.of(2026,9,1,10,0)),"answers_json","{\"1\":\"好\"}","nickname","测试用户","phone","13800000000")));
  AssetController controller=new AssetController(tempDir.toString(),"http://localhost",db,mock(PlatformService.class),mock(ImageCompressionService.class),new LabeledQrImageRenderer(),new ObjectMapper());

  var response=controller.exportQuestionnaire(4L);

  assertEquals(200,response.getStatusCode().value());
  assertEquals("attachment; filename=questionnaire-4-statistics.xlsx",response.getHeaders().getFirst("Content-Disposition"));
  try(XSSFWorkbook workbook=new XSSFWorkbook(new ByteArrayInputStream(response.getBody()))){
   assertEquals("统计汇总",workbook.getSheetAt(0).getSheetName());
   assertEquals("答卷明细",workbook.getSheetAt(1).getSheetName());
   assertEquals("好",workbook.getSheetAt(0).getRow(1).getCell(2).getStringCellValue());
   assertEquals("1",workbook.getSheetAt(0).getRow(1).getCell(3).getStringCellValue());
   assertEquals("100.00%",workbook.getSheetAt(0).getRow(1).getCell(4).getStringCellValue());
   assertEquals("测试用户",workbook.getSheetAt(1).getRow(1).getCell(1).getStringCellValue());
   assertEquals("好",workbook.getSheetAt(1).getRow(1).getCell(3).getStringCellValue());
  }
 }

 @Test void unknownQuestionnaireIsRejected() throws Exception{
  MybatisDatabase db=mock(MybatisDatabase.class);
  when(db.queryForMap(anyString(),any(Object[].class))).thenThrow(new EmptyResultDataAccessException(1));
  AssetController controller=new AssetController(tempDir.toString(),"http://localhost",db,mock(PlatformService.class),mock(ImageCompressionService.class),new LabeledQrImageRenderer(),new ObjectMapper());

  var error=assertThrows(com.wx.community.api.BusinessException.class,()->controller.exportQuestionnaire(404L));
  assertEquals("NOT_FOUND",error.code);
 }
}
