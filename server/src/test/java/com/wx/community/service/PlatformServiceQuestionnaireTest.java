package com.wx.community.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wx.community.api.BusinessException;
import org.junit.jupiter.api.Test;
import com.wx.community.data.MybatisDatabase;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PlatformServiceQuestionnaireTest {
 private PlatformService service(MybatisDatabase db){return new PlatformService(db,new ObjectMapper(),"a-qr-secret-that-is-long-enough-for-tests");}

 @Test void activeQuestionnaireChecksWhetherThePinnedQuestionnaireWasEverAnswered(){
  MybatisDatabase db=mock(MybatisDatabase.class);
  Map<String,Object> questionnaire=new LinkedHashMap<>();
  questionnaire.put("id",7L); questionnaire.put("name","置顶问卷"); questionnaire.put("pinned",true);
  questionnaire.put("start_time",Timestamp.valueOf(LocalDateTime.now().minusDays(1)));
  when(db.queryForList(anyString(),any(Object[].class))).thenReturn(List.of(questionnaire),List.of(Map.of("id",71L,"title","满意度")));

  Map<String,Object> result=service(db).activeQuestionnaire(23L);

  assertSame(questionnaire.get("id"),result.get("id"));
  assertEquals(false,result.get("completedThisMonth"));
  assertEquals(List.of(Map.of("id",71L,"title","满意度")),result.get("questions"));
  verify(db).queryForList(argThat(sql -> sql.contains("selected.pinned desc") && sql.contains("r.questionnaire_id=q.id") && !sql.contains("response_month")),eq(23L),eq(23L));
  verify(db).queryForList(startsWith("select * from questionnaire_questions"),any(Object[].class));
 }

 @Test void activeQuestionnaireReturnsNullWhenNoEffectiveUnansweredQuestionnaireExists(){
  MybatisDatabase db=mock(MybatisDatabase.class);
  when(db.queryForList(anyString(),any(Object[].class))).thenReturn(List.of());

  assertNull(service(db).activeQuestionnaire(23L));
  verify(db,never()).queryForList(startsWith("select * from questionnaire_questions"),any(Object[].class));
 }

 @Test void availableQuestionnaireReturnsCompletedQuestionnaireForCheckinPage(){
  MybatisDatabase db=mock(MybatisDatabase.class);
  Map<String,Object> questionnaire=Map.of("id",8L,"name","已填写的置顶问卷");
  Map<String,Object> activeQuestion=Map.of("id",81L);
  Map<String,Object> deletedAnsweredQuestion=Map.of("id",82L,"deleted_at",LocalDateTime.now());
  Map<String,Object> deletedUnansweredQuestion=Map.of("id",83L,"deleted_at",LocalDateTime.now());
  when(db.queryForList(startsWith("select q.* from questionnaires q where q.status='PUBLISHED'")))
      .thenReturn(List.of(questionnaire));
  when(db.queryForList(startsWith("select questionnaire_id,answers_json"),eq(23L),eq(8L)))
      .thenReturn(List.of(Map.of("questionnaire_id",8L,"answers_json","""
          {"81":["选项一","选项二"],"82":{"value":"其他","otherText":"已填写的说明"}}
          """)));
  when(db.queryForList(startsWith("select * from questionnaire_questions"),eq(8L)))
      .thenReturn(List.of(activeQuestion,deletedAnsweredQuestion,deletedUnansweredQuestion));

  Map<String,Object> result=service(db).availableQuestionnaire(23L);

  assertEquals(8L,result.get("id"));
  assertEquals(true,result.get("completedThisMonth"));
  assertEquals(true,result.get("completed"));
  assertEquals(Map.of("81",List.of("选项一","选项二"),"82",Map.of("value","其他","otherText","已填写的说明")),result.get("submittedAnswers"));
  assertEquals(List.of(activeQuestion,deletedAnsweredQuestion),result.get("questions"));
 }

 @Test void questionnaireDetailReturnsSavedAnswersForTheSameQuestionnaireOnly(){
  MybatisDatabase db=mock(MybatisDatabase.class);
  when(db.queryForList(startsWith("select questionnaire_id,answers_json"),eq(23L),eq(8L)))
      .thenReturn(List.of(Map.of("questionnaire_id",8L,"answers_json","{\"81\":\"宁波大学\",\"82\":\"希望增加活动\"}")));
  when(db.queryForList(startsWith("select questionnaire_id,answers_json"),eq(23L),eq(9L))).thenReturn(List.of());
  when(db.queryForMap("select q.* from questionnaires q where q.id=#{}",8L)).thenReturn(Map.of("id",8L));
  when(db.queryForMap(argThat(sql->sql.contains("q.status='PUBLISHED'")&&sql.contains("now() between")),eq(9L)))
      .thenReturn(Map.of("id",9L));
  PlatformService service=service(db);

  Map<String,Object> answered=service.questionnaire(23L,8L);
  assertEquals(true,answered.get("completedThisMonth"));
  assertEquals(Map.of("81","宁波大学","82","希望增加活动"),answered.get("submittedAnswers"));

  Map<String,Object> different=service.questionnaire(23L,9L);
  assertEquals(false,different.get("completedThisMonth"));
  assertFalse(different.containsKey("submittedAnswers"));
 }

 @Test void questionnaireWithoutAResponseRemainsAvailableToFill(){
  MybatisDatabase db=mock(MybatisDatabase.class);
  when(db.queryForList(startsWith("select q.* from questionnaires q where q.status='PUBLISHED'")))
      .thenReturn(List.of(Map.of("id",9L)));
  when(db.queryForList(startsWith("select questionnaire_id,answers_json"),eq(24L),eq(9L))).thenReturn(List.of());

  Map<String,Object> result=service(db).availableQuestionnaire(24L);

  assertEquals(9L,result.get("id"));
  assertEquals(false,result.get("completedThisMonth"));
  assertFalse(result.containsKey("submittedAnswers"));
 }

 @Test void dismissQuestionnairePopupChecksQuestionnaireAndPersistsDismissal(){
  MybatisDatabase db=mock(MybatisDatabase.class);
  when(db.queryForMap("select id from questionnaires where id=#{}",9L)).thenReturn(Map.of("id",9L));

  service(db).dismissQuestionnairePopup(4L,9L);

  verify(db).queryForMap("select id from questionnaires where id=#{}",9L);
  verify(db).update(startsWith("insert into questionnaire_popup_dismissals"),eq(4L),eq(9L),any(LocalDateTime.class));
 }

 @Test void submissionSnapshotsAndAwardsConfiguredQuestionnairePoints(){
  MybatisDatabase db=mock(MybatisDatabase.class);
  Map<String,Object> questionnaire=new LinkedHashMap<>();
  questionnaire.put("id",9L);
  questionnaire.put("name","就业调查");
  questionnaire.put("reward_points",275);
  Map<String,Object> profile=new LinkedHashMap<>();
  profile.put("id",4L);
  profile.put("points",275);
  when(db.queryForMap(startsWith("select * from questionnaires"),eq(9L))).thenReturn(questionnaire);
  when(db.queryForMap("select id from users where id=#{} for update",4L)).thenReturn(Map.of("id",4L));
  when(db.queryForList(startsWith("select id from questionnaire_responses"),eq(9L),eq(4L))).thenReturn(List.of());
  when(db.queryForList(startsWith("select id,title from questionnaire_questions"),eq(9L))).thenReturn(List.of());
  when(db.queryForObject(startsWith("select count(*) from point_logs"),eq(Integer.class),any())).thenReturn(0);
  when(db.queryForMap(startsWith("select id from users"),eq(4L))).thenReturn(Map.of("id",4L));
  when(db.queryForObject(startsWith("select points from users"),eq(Integer.class),eq(4L))).thenReturn(275);
  when(db.queryForList(startsWith("select * from point_lots"),eq(4L))).thenReturn(List.of());
  when(db.queryForMap(startsWith("select id,nickname"),eq(4L))).thenReturn(profile);
  when(db.insert(anyString(),any(Object[].class))).thenReturn(88L);

  Map<String,Object> result=service(db).submitQuestionnaire(4L,9L,Map.of());

  assertEquals(275,result.get("questionnaireRewardPoints"));
  verify(db).update(startsWith("insert into questionnaire_responses"),eq(9L),eq(4L),anyString(),anyString(),eq(275),any(LocalDateTime.class));
  verify(db).update("update users set points=points+#{} where id=#{}",275,4L);
  verify(db).update(startsWith("insert into point_lots"),eq(4L),eq(88L),eq(275),eq(275),any(LocalDateTime.class));
 }

 @Test void submissionRejectsAQuestionnaireAlreadyAnsweredInAnEarlierMonth(){
  MybatisDatabase db=mock(MybatisDatabase.class);
  when(db.queryForMap(startsWith("select * from questionnaires"),eq(9L))).thenReturn(Map.of("id",9L,"name","就业调查"));
  when(db.queryForMap("select id from users where id=#{} for update",4L)).thenReturn(Map.of("id",4L));
  when(db.queryForList(startsWith("select id from questionnaire_responses"),eq(9L),eq(4L)))
      .thenReturn(List.of(Map.of("id",88L)));

  BusinessException error=assertThrows(BusinessException.class,()->service(db).submitQuestionnaire(4L,9L,Map.of()));

  assertEquals("QUESTIONNAIRE_ALREADY_SUBMITTED",error.code);
  assertEquals("该调查问卷已经填写过",error.getMessage());
  verify(db,never()).update(startsWith("insert into questionnaire_responses"),any(Object[].class));
 }
}
