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

class PlatformServiceQrTest {
 private PlatformService service(){return new PlatformService(mock(MybatisDatabase.class),new ObjectMapper(),"a-qr-secret-that-is-long-enough-for-tests");}

 @Test void malformedQrIsRejectedBeforeDatabaseAccess(){
  BusinessException error=assertThrows(BusinessException.class,()->service().verifyActivity(1L,"not-a-token","QR"));
  assertEquals("INVALID_QR",error.code);
 }

 @Test void tamperedQrIsRejected(){
  PlatformService service=service();
  String token=service.qrToken(9L);
  String tampered="8"+token.substring(1);
  BusinessException error=assertThrows(BusinessException.class,()->service.verifyActivity(1L,tampered,"QR"));
  assertEquals("INVALID_QR",error.code);
 }

 @Test void qrTokenIsStableForAnActivity(){
  PlatformService service=service();
  assertEquals(service.qrToken(9L),service.qrToken(9L));
  assertNotEquals(service.qrToken(9L),service.qrToken(10L));
 }

 @Test void distanceUsesMeters(){
  assertEquals(0,PlatformService.distanceMeters(29.817,121.55,29.817,121.55),0.01);
  assertEquals(111.2,PlatformService.distanceMeters(29.817,121.55,29.818,121.55),1.0);
 }

 @Test void invalidNonFiniteLocationIsRejectedBeforeDatabaseAccess(){
  BusinessException error=assertThrows(BusinessException.class,()->service().locationCheckIn(1L,9L,Double.NaN,121.55,10,null));
  assertEquals("INVALID_LOCATION",error.code);
 }

 @Test void qrOnlyActivityRejectsLocationCheckIn(){
  MybatisDatabase db=mock(MybatisDatabase.class);
  when(db.queryForMap(anyString(),any(Object[].class))).thenReturn(activity("QR",200));
  BusinessException error=assertThrows(BusinessException.class,()->service(db).locationCheckIn(1L,9L,29.817,121.55,10,null));
  assertEquals("CHECKIN_METHOD_NOT_ALLOWED",error.code);
  verify(db,never()).update(anyString(),any(Object[].class));
 }

 @Test void locationOutsideConfiguredRadiusIsRejected(){
  MybatisDatabase db=mock(MybatisDatabase.class);
  when(db.queryForMap(anyString(),any(Object[].class))).thenReturn(activity("BOTH",100));
  PlatformService service=service(db);
  BusinessException error=assertThrows(BusinessException.class,()->service.locationCheckIn(1L,9L,29.818,121.55,10,service.qrToken(9L)));
  assertEquals("OUTSIDE_CHECKIN_RANGE",error.code);
  verify(db,never()).update(anyString(),any(Object[].class));
 }

 @Test void locationAtRadiusIsAcceptedAndRepeatCheckInIsIdempotent(){
  MybatisDatabase db=mock(MybatisDatabase.class);
  double latitude=29.818;
  double radius=PlatformService.distanceMeters(latitude,121.55,29.817,121.55);
  Map<String,Object> activity=activity("BOTH",radius);
  Map<String,Object> checkedIn=Map.of("status","CHECKED_IN","checkin_method","LOCATION");
  when(db.queryForMap(anyString(),any(Object[].class))).thenReturn(activity,checkedIn);
  when(db.update(startsWith("update activity_participations"),any(Object[].class))).thenReturn(0);
  PlatformService service=service(db);
  Map<String,Object> result=service.locationCheckIn(1L,9L,latitude,121.55,8,service.qrToken(9L));
  assertEquals("CHECKED_IN",result.get("status"));
  assertEquals(true,result.get("alreadyCheckedIn"));
  verify(db,times(1)).update(startsWith("update activity_participations"),any(Object[].class));
  verify(db,never()).update(startsWith("update users set points"),any(Object[].class));
 }

 @Test void locationCheckInOutsideActivityTimeIsRejected(){
  MybatisDatabase db=mock(MybatisDatabase.class);
  Map<String,Object> activity=activity("BOTH",200);
  activity.put("start_time",Timestamp.valueOf(LocalDateTime.now().plusDays(1)));
  when(db.queryForMap(anyString(),any(Object[].class))).thenReturn(activity);
  PlatformService service=service(db);
  BusinessException error=assertThrows(BusinessException.class,()->service.locationCheckIn(1L,9L,29.817,121.55,10,service.qrToken(9L)));
  assertEquals("ACTIVITY_NOT_RUNNING",error.code);
  verify(db,never()).update(anyString(),any(Object[].class));
 }

 @Test void combinedCheckInIsAllowedFromMidnightOnActivityDate(){
  MybatisDatabase db=mock(MybatisDatabase.class);
  Map<String,Object> activity=activity("BOTH",200);
  activity.put("participation_status","REGISTERED");
  activity.put("start_time",Timestamp.valueOf(LocalDateTime.now().withHour(23).withMinute(59).withSecond(0)));
  when(db.queryForMap(anyString(),any(Object[].class))).thenReturn(activity);
  PlatformService service=service(db);
  Map<String,Object> result=service.verifyActivity(1L,service.qrToken(9L),"QR");
  assertEquals(true,result.get("requiresLocation"));
 }

 @Test void repeatedQrCheckInReturnsExistingParticipationWithoutAwardingAgain(){
  MybatisDatabase db=mock(MybatisDatabase.class);
 Map<String,Object> activity=activity("QR",200);
  activity.put("participation_status","CHECKED_IN");
  Map<String,Object> checkedIn=Map.of("status","CHECKED_IN","checkin_method","QR");
  when(db.queryForMap(anyString(),any(Object[].class))).thenReturn(activity,checkedIn);

  Map<String,Object> result=service(db).verifyActivity(1L,service(db).qrToken(9L),"QR");

  assertEquals(true,result.get("alreadyCheckedIn"));
  assertEquals("CHECKED_IN",result.get("status"));
  verify(db,never()).update(anyString(),any(Object[].class));
  verify(db,never()).queryForObject(startsWith("select count(*) from point_logs"),eq(Integer.class),any());
 }

 @Test void qrCheckInWithoutRegistrationReturnsClearBusinessError(){
  MybatisDatabase db=mock(MybatisDatabase.class);
  Map<String,Object> activity=activity("QR",200);
  when(db.queryForMap(anyString(),any(Object[].class)))
      .thenReturn(activity)
      .thenThrow(new org.springframework.dao.EmptyResultDataAccessException(1));
  when(db.update(startsWith("update activity_participations"),any(Object[].class))).thenReturn(0);
  PlatformService service=service(db);

  BusinessException error=assertThrows(BusinessException.class,()->service.verifyActivity(1L,service.qrToken(9L),"QR"));

  assertEquals("NOT_REGISTERED",error.code);
  assertEquals("请先报名活动",error.getMessage());
  verify(db,never()).update(startsWith("update users set points"),any(Object[].class));
 }

 @Test void qrAndLocationCannotBothAwardTheSameActivity(){
  MybatisDatabase db=mock(MybatisDatabase.class);
  Map<String,Object> activity=activity("BOTH",200);
  activity.put("participation_status","CHECKED_IN");
  Map<String,Object> checkedIn=Map.of("status","CHECKED_IN","checkin_method","QR");
  when(db.queryForMap(anyString(),any(Object[].class))).thenReturn(activity,checkedIn,activity,checkedIn);
  when(db.update(startsWith("update activity_participations"),any(Object[].class))).thenReturn(0);

  PlatformService service=service(db);
  assertEquals(true,service.verifyActivity(1L,service.qrToken(9L),"QR").get("alreadyCheckedIn"));
  assertEquals(true,service.locationCheckIn(1L,9L,29.817,121.55,5,service.qrToken(9L)).get("alreadyCheckedIn"));

  verify(db,never()).update(startsWith("update users set points"),any(Object[].class));
 }

 @Test void qrScanForCombinedActivityRequiresLocation(){
  MybatisDatabase db=mock(MybatisDatabase.class);
  Map<String,Object> activity=activity("BOTH",200);
  activity.put("participation_status","REGISTERED");
  when(db.queryForMap(anyString(),any(Object[].class))).thenReturn(activity);
  PlatformService service=service(db);
  Map<String,Object> result=service.verifyActivity(1L,service.qrToken(9L),"QR");
  assertEquals(true,result.get("requiresLocation"));
  verify(db,never()).update(anyString(),any(Object[].class));
 }

 @Test void registrationAcceptsLocalDateTimeValuesReturnedByMysql(){
  MybatisDatabase db=mock(MybatisDatabase.class);
  Map<String,Object> activity=activity("QR",200);
  activity.put("status","PUBLISHED");
  activity.put("signup_start",LocalDateTime.now().minusHours(1));
  activity.put("signup_end",LocalDateTime.now().plusHours(1));
  Map<String,Object> profile=completeProfile();
  when(db.queryForMap(anyString(),any(Object[].class))).thenReturn(profile,activity);
  when(db.update(startsWith("insert into activity_participations"),any(Object[].class))).thenReturn(1);
  assertSame(activity,service(db).registerActivity(1L,9L));
  verify(db,times(1)).update(startsWith("insert into activity_participations"),any(Object[].class));
 }

 @Test void repeatedRegistrationReturnsCurrentParticipationWithoutAnotherInsert(){
  MybatisDatabase db=mock(MybatisDatabase.class);
 Map<String,Object> activity=activity("QR",200);
 activity.put("participation_status","REGISTERED");
  Map<String,Object> profile=completeProfile();
  when(db.queryForMap(anyString(),any(Object[].class))).thenReturn(profile,activity);
  assertSame(activity,service(db).registerActivity(1L,9L));
  verify(db,never()).update(startsWith("insert into activity_participations"),any(Object[].class));
 }

 @Test void dashboardTrendUsesExpectedBucketCounts(){
  MybatisDatabase db=mock(MybatisDatabase.class);
  when(db.queryForList(anyString(),any(Object[].class))).thenReturn(List.of());
  PlatformService service=service(db);
  assertEquals(5,((java.util.List<?>)service.dashboardTrends("year").get("labels")).size());
  assertEquals(12,((java.util.List<?>)service.dashboardTrends("month").get("labels")).size());
  assertEquals(30,((java.util.List<?>)service.dashboardTrends("day").get("labels")).size());
 }

 @Test void activityListExcludesEventsThatHaveAlreadyEnded(){
  MybatisDatabase db=mock(MybatisDatabase.class);
  when(db.queryForList(anyString(),any(Object[].class))).thenReturn(List.of());
  assertTrue(service(db).activities(null).isEmpty());
  verify(db).queryForList(argThat(sql->sql.contains("a.end_time>=now()")),any(Object[].class));
 }

 private PlatformService service(MybatisDatabase db){return new PlatformService(db,new ObjectMapper(),"a-qr-secret-that-is-long-enough-for-tests");}
 private Map<String,Object> completeProfile(){Map<String,Object> user=new LinkedHashMap<>();user.put("id",1L);user.put("real_name","张三");user.put("gender","男");user.put("birth_date",java.sql.Date.valueOf("1996-05-10"));user.put("grade_year",2014);user.put("graduation_school","宁波大学");user.put("major_direction","计算机");user.put("city","宁波");user.put("phone","13800000000");return user;}
 private Map<String,Object> activity(String mode,double radius){
  Map<String,Object> activity=new LinkedHashMap<>();
  activity.put("id",9L); activity.put("title","测试活动"); activity.put("checkin_mode",mode);
  activity.put("latitude",29.817); activity.put("longitude",121.55); activity.put("checkin_radius_m",radius);
  activity.put("start_time",Timestamp.valueOf(LocalDateTime.now().minusHours(1)));
  activity.put("end_time",Timestamp.valueOf(LocalDateTime.now().plusHours(1)));
  return activity;
 }
}
