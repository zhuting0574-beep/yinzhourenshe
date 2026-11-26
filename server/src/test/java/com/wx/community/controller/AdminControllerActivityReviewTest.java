package com.wx.community.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wx.community.api.BusinessException;
import com.wx.community.security.AuthUser;
import com.wx.community.security.TokenService;
import com.wx.community.service.HtmlSanitizer;
import com.wx.community.service.PlatformService;
import org.junit.jupiter.api.Test;
import com.wx.community.data.MybatisDatabase;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.AdditionalMatchers.aryEq;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AdminControllerActivityReviewTest {
 @Test void batchApprovalUpdatesAllSelectedRowsWithReviewer(){
  MybatisDatabase db=mock(MybatisDatabase.class);
  when(db.queryForObject(contains("review_required=true"),eq(Integer.class),eq(6L))).thenReturn(1);
  when(db.queryForMap(contains("for update"),eq(6L))).thenReturn(Map.of("review_required",true,"participant_limit",0));
  when(db.queryForList(contains("activity_participations"),any(Object[].class))).thenReturn(List.of(Map.of("id",11L,"status","PENDING_REVIEW"),Map.of("id",12L,"status","REJECTED")));
  when(db.update(startsWith("update activity_participations set status=#{}"),any(Object[].class))).thenReturn(2);

  Map<?,?> result=(Map<?,?>)controller(db).reviewActivity(6L,new AuthUser("ADMIN",3L),Map.of("ids",List.of(11,12),"action","APPROVE")).data();

  assertEquals(2,result.get("updated"));assertEquals("REGISTERED",result.get("status"));
  verify(db).update(startsWith("update activity_participations set status=#{}"),any(Object[].class));
 }

 @Test void checkedInParticipantMakesWholeBatchFail(){
  MybatisDatabase db=mock(MybatisDatabase.class);
  when(db.queryForObject(contains("review_required=true"),eq(Integer.class),eq(6L))).thenReturn(1);
  when(db.queryForMap(contains("for update"),eq(6L))).thenReturn(Map.of("review_required",true,"participant_limit",0));
  when(db.queryForList(contains("activity_participations"),any(Object[].class))).thenReturn(List.of(Map.of("id",11L,"status","CHECKED_IN")));

  BusinessException error=assertThrows(BusinessException.class,()->controller(db).reviewActivity(6L,new AuthUser("ADMIN",3L),Map.of("ids",List.of(11),"action","REJECT")));

  assertEquals("ALREADY_CHECKED_IN",error.code);verify(db,never()).update(startsWith("update activity_participations set status=#{}"),any(Object[].class));
 }

 @Test void enablingReviewMovesRegisteredButKeepsCheckedInAndRejected(){
  MybatisDatabase db=mock(MybatisDatabase.class);
  when(db.queryForMap(contains("for update"),eq(7L))).thenReturn(Map.of("review_required",false));
  when(db.queryForList(contains("select id,status from activity_participations"),any(Object[].class))).thenReturn(List.of(
    Map.of("id",21L,"status","REGISTERED"),Map.of("id",22L,"status","CHECKED_IN"),Map.of("id",23L,"status","REJECTED")));
  when(db.queryForMap(argThat((String sql)->!sql.contains("for update")),eq(7L))).thenReturn(Map.of("id",7L,"review_required",true));

  controller(db).updateActivity(7L,activityBody(true,0));

  verify(db).update(contains("status='PENDING_REVIEW'"),eq(7L));
  verify(db).update(contains("set title="),any(Object[].class));
 }

 @Test void disablingReviewApprovesPendingWithinLimitAndRejectsOverflow(){
  MybatisDatabase db=mock(MybatisDatabase.class);
  when(db.queryForMap(contains("for update"),eq(8L))).thenReturn(Map.of("review_required",true));
  when(db.queryForList(contains("select id,status from activity_participations"),any(Object[].class))).thenReturn(List.of(
    Map.of("id",31L,"status","PENDING_REVIEW"),Map.of("id",32L,"status","PENDING_REVIEW"),Map.of("id",33L,"status","REGISTERED")));
  when(db.queryForMap(argThat((String sql)->!sql.contains("for update")),eq(8L))).thenReturn(Map.of("id",8L,"review_required",false));

  controller(db).updateActivity(8L,activityBody(false,2));

  verify(db).update(contains("set status=#{},reviewed_by=null"),aryEq(new Object[]{"REGISTERED",null,8L,31L}));
  verify(db).update(contains("set status=#{},reviewed_by=null"),aryEq(new Object[]{"REJECTED","报名人数已满",8L,32L}));
 }

 private Map<String,Object> activityBody(boolean review,int limit){
  Map<String,Object> body=new java.util.LinkedHashMap<>();
  body.put("title","测试活动");body.put("coverUrl",null);body.put("description","<p><br></p>");
  body.put("signupStart",null);body.put("signupEnd",null);body.put("startTime",null);body.put("endTime",null);
  body.put("points",100);body.put("placeName",null);body.put("address",null);body.put("latitude",null);body.put("longitude",null);
  body.put("checkinMode","QR");body.put("checkinRadiusM",200);body.put("status","DRAFT");body.put("reviewRequired",review);body.put("participantLimit",limit);
  return body;
 }

 private AdminController controller(MybatisDatabase db){return new AdminController(db,mock(PlatformService.class),mock(TokenService.class),mock(PasswordEncoder.class),new ObjectMapper(),new HtmlSanitizer());}
}
