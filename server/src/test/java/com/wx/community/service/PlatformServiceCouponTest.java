package com.wx.community.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wx.community.api.BusinessException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import com.wx.community.data.MybatisDatabase;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PlatformServiceCouponTest {
 @ParameterizedTest
 @CsvSource({
  "DAILY,2026-12-08T23:59:59,2026-12-08T00:00:00",
  "DAILY,2027-01-01T00:00:00,2027-01-01T00:00:00",
  "WEEKLY,2027-01-03T23:59:59,2026-12-28T00:00:00",
  "WEEKLY,2027-01-04T00:00:00,2027-01-04T00:00:00",
  "MONTHLY,2028-02-29T23:59:59,2028-02-01T00:00:00",
  "MONTHLY,2028-03-01T00:00:00,2028-03-01T00:00:00",
  "QUARTERLY,2026-12-31T23:59:59,2026-10-01T00:00:00",
  "QUARTERLY,2027-01-01T00:00:00,2027-01-01T00:00:00",
  "QUARTERLY,2027-04-01T00:00:00,2027-04-01T00:00:00",
  "YEARLY,2026-12-31T23:59:59,2026-01-01T00:00:00",
  "YEARLY,2027-01-01T00:00:00,2027-01-01T00:00:00"
 })
 void claimPeriodsUseNaturalCalendarBoundaries(String period,String now,String expected){
  PlatformService service=new PlatformService(mock(MybatisDatabase.class),new ObjectMapper(),"coupon-test-secret-long-enough");
  assertEquals(LocalDateTime.parse(expected),service.claimPeriodStart(LocalDateTime.parse(now),period));
 }

 @Test void exchangeReadsCommittedClaimsAfterWaitingForLocks() throws Exception {
  var transaction=PlatformService.class.getMethod("exchange",Long.class,Long.class,String.class).getAnnotation(org.springframework.transaction.annotation.Transactional.class);
  assertEquals(org.springframework.transaction.annotation.Isolation.READ_COMMITTED,transaction.isolation());
  MybatisDatabase db=mock(MybatisDatabase.class);long uid=7L,pid=9L;
  Map<String,Object> committed=Map.of("id",501L,"status","PICKED_UP");
  when(db.queryForList(startsWith("select * from orders where user_id=#{} and idempotency_key=#{}"),any(Object[].class))).thenReturn(List.of(),List.of(committed));
  when(db.queryForMap(startsWith("select * from products where id=#{}"),eq(pid))).thenReturn(Map.of("id",pid,"status","ON_SALE"));
  when(db.queryForMap("select * from users where id=#{} for update",uid)).thenReturn(Map.of("id",uid));
  assertEquals(committed,new PlatformService(db,new ObjectMapper(),"coupon-test-secret-long-enough").exchange(uid,pid,"same-request"));
  verify(db,never()).insert(anyString(),any(Object[].class));
 }

 @Test void couponExchangeAllocatesOneCodeAndCreatesPickedUpOrder(){
  MybatisDatabase db=mock(MybatisDatabase.class);long uid=7L,pid=9L;
  when(db.queryForList(startsWith("select * from orders where user_id=#{} and idempotency_key=#{}"),any(Object[].class))).thenReturn(List.of());
  when(db.queryForMap(startsWith("select * from products where id=#{}"),eq(pid))).thenReturn(Map.of("id",pid,"name","二维码券","product_type","METRO_COUPON","points_cost",20,"per_user_limit",2,"status","ON_SALE"));
  when(db.queryForMap("select * from users where id=#{} for update",uid)).thenReturn(Map.of("id",uid,"points",100,"phone","13800000000"));
  when(db.queryForObject("select count(*) from orders where user_id=#{} and product_id=#{} and status<>'CANCELED'",Integer.class,uid,pid)).thenReturn(0);
  when(db.queryForList(startsWith("select * from product_coupon_codes"),any(Object[].class))).thenReturn(List.of(Map.of("id",33L,"code_value","METRO-001")));
  when(db.queryForList(contains("expires_at<=now()"),eq(uid))).thenReturn(List.of());
  when(db.queryForList(contains("expires_at>now()"),eq(uid))).thenReturn(List.of(Map.of("id",44L,"available_amount",100,"expires_at",Timestamp.valueOf(LocalDateTime.now().plusDays(10)))));
  when(db.queryForObject("select points from users where id=#{}",Integer.class,uid)).thenReturn(80);
  when(db.queryForMap("select * from orders where id=#{}",501L)).thenReturn(Map.of("id",501L,"status","PICKED_UP","product_type","METRO_COUPON","coupon_code_snapshot","METRO-001"));
  when(db.update(anyString(),any(Object[].class))).thenReturn(1);
  when(db.insert(anyString(),any(Object[].class))).thenReturn(501L,701L);

  Map<String,Object> order=new PlatformService(db,new ObjectMapper(),"coupon-test-secret-long-enough").exchange(uid,pid,"request-1");

  assertEquals("PICKED_UP",order.get("status"));
  assertEquals("METRO-001",order.get("coupon_code_snapshot"));
  verify(db).update(startsWith("update product_coupon_codes set status='ASSIGNED'"),eq(501L),eq(uid),any(LocalDateTime.class),eq(33L));
  verify(db,never()).update(startsWith("update products set stock=stock-1"),any(Object[].class));
 }

 @Test void enforcesDailyCouponClaimLimitUsingTheCurrentPeriodStart(){
  MybatisDatabase db=mock(MybatisDatabase.class);long uid=7L,pid=9L;
  when(db.queryForList(startsWith("select * from orders where user_id=#{} and idempotency_key=#{}"),any(Object[].class))).thenReturn(List.of());
  when(db.queryForMap(startsWith("select * from products where id=#{} and status in"),eq(pid))).thenReturn(Map.of("id",pid,"name","二维码券","product_type","METRO_COUPON","points_cost",20,"per_user_limit",2,"claim_period","DAILY","status","ON_SALE"));
  when(db.queryForMap("select * from users where id=#{} for update",uid)).thenReturn(Map.of("id",uid,"points",100,"phone","13800000000"));
  when(db.queryForObject(contains("created_at>=#{}"),eq(Integer.class),eq(uid),eq(pid),any(LocalDateTime.class))).thenReturn(2);
  PlatformService service=new PlatformService(db,new ObjectMapper(),"coupon-test-secret-long-enough");

  BusinessException error=assertThrows(BusinessException.class,()->service.exchange(uid,pid,"daily-limit-request"));

  assertEquals("CLAIM_LIMIT_REACHED",error.code);
  verify(db).queryForObject(contains("created_at>=#{}"),eq(Integer.class),eq(uid),eq(pid),any(LocalDateTime.class));
  verify(db,never()).queryForList(startsWith("select * from product_coupon_codes"),any(Object[].class));
  verify(db,never()).insert(anyString(),any(Object[].class));
 }

 @Test void zeroCouponClaimLimitSkipsLimitChecks(){
  MybatisDatabase db=mock(MybatisDatabase.class);long uid=7L,pid=9L;
  when(db.queryForList(startsWith("select * from orders where user_id=#{} and idempotency_key=#{}"),any(Object[].class))).thenReturn(List.of());
  when(db.queryForMap(startsWith("select * from products where id=#{} and status in"),eq(pid))).thenReturn(Map.of("id",pid,"name","兑换券","product_type","COFFEE_COUPON","points_cost",20,"per_user_limit",0,"claim_period","MONTHLY","status","ON_SALE"));
  when(db.queryForMap("select * from users where id=#{} for update",uid)).thenReturn(Map.of("id",uid,"points",100,"phone","13800000000"));
  when(db.queryForList(startsWith("select * from product_coupon_codes"),any(Object[].class))).thenReturn(List.of());
  PlatformService service=new PlatformService(db,new ObjectMapper(),"coupon-test-secret-long-enough");

  BusinessException error=assertThrows(BusinessException.class,()->service.exchange(uid,pid,"unlimited-request"));

  assertEquals("OUT_OF_STOCK",error.code);
  verify(db,never()).queryForObject(contains("from orders where user_id=#{} and product_id=#{}"),eq(Integer.class),any(Object[].class));
  verify(db,never()).queryForObject(contains("created_at>=#{}"),eq(Integer.class),any(Object[].class));
 }

 @Test void allocatedCouponOrderCannotBeCanceledOrReopened(){
  MybatisDatabase db=mock(MybatisDatabase.class);
  when(db.queryForMap("select * from orders where id=#{} for update",88L)).thenReturn(Map.of("id",88L,"status","PICKED_UP","product_type","COFFEE_COUPON"));
  PlatformService service=new PlatformService(db,new ObjectMapper(),"coupon-test-secret-long-enough");
  BusinessException error=assertThrows(BusinessException.class,()->service.cancelOrRevertOrder(88L,null,2L));
  assertEquals("COUPON_ORDER_FINAL",error.code);
  verify(db,never()).update(startsWith("update orders set status="),any(Object[].class));
 }

 @Test void barcodeCouponCanBeReadByItsOwner(){
  MybatisDatabase db=mock(MybatisDatabase.class);
  Map<String,Object> row=new LinkedHashMap<>();row.put("id",91L);row.put("product_type","BARCODE_COUPON");row.put("coupon_code_snapshot","BAR-001");
  when(db.queryForMap(contains("BARCODE_COUPON"),eq(91L),eq(12L))).thenReturn(row);

  Map<String,Object> coupon=new PlatformService(db,new ObjectMapper(),"coupon-test-secret-long-enough").couponForOrder(12L,91L);

  assertEquals("BARCODE_COUPON",coupon.get("product_type"));
  assertEquals("BAR-001",coupon.get("code"));
 }

 @Test void scheduledProductsArePublishedByMinuteJob(){
  MybatisDatabase db=mock(MybatisDatabase.class);when(db.update(startsWith("update products set status='ON_SALE'"))).thenReturn(3);
  new PlatformService(db,new ObjectMapper(),"coupon-test-secret-long-enough").activateScheduledProducts();
  verify(db).update(contains("publish_at<=now()"));
 }

 @Test void scheduledProductIsReturnedForPrelaunchDisplay(){
  MybatisDatabase db=mock(MybatisDatabase.class);LocalDateTime now=LocalDateTime.now().plusHours(2);
  when(db.queryForList(startsWith("select p.id,p.name,p.product_type"),any(Object[].class))).thenReturn(List.of(Map.of("id",9L,"status","SCHEDULED","publish_at",Timestamp.valueOf(now))));

  Map<String,Object> product=new PlatformService(db,new ObjectMapper(),"coupon-test-secret-long-enough").products().get(0);

  assertEquals(true,product.get("is_prelaunch"));
  assertEquals(Timestamp.valueOf(now),product.get("publish_at"));
  verify(db).queryForList(contains("p.status in ('ON_SALE','SCHEDULED')"),any(Object[].class));
 }

 @Test void scheduledProductCannotBeExchangedBeforePublishTime(){
  MybatisDatabase db=mock(MybatisDatabase.class);long uid=7L,pid=9L;
  when(db.queryForList(startsWith("select * from orders where user_id=#{} and idempotency_key=#{}"),any(Object[].class))).thenReturn(List.of());
  when(db.queryForMap(startsWith("select * from products where id=#{} and status in"),eq(pid))).thenReturn(Map.of("id",pid,"status","SCHEDULED","publish_at",Timestamp.valueOf(LocalDateTime.now().plusHours(1))));
  when(db.queryForObject(contains("publish_at is null or publish_at>now()"),eq(Integer.class),eq(pid))).thenReturn(1);
  PlatformService service=new PlatformService(db,new ObjectMapper(),"coupon-test-secret-long-enough");

  BusinessException error=assertThrows(BusinessException.class,()->service.exchange(uid,pid,"scheduled-request"));

  assertEquals("PRODUCT_NOT_STARTED",error.code);
  verify(db,never()).queryForMap("select * from users where id=#{} for update",uid);
  verify(db,never()).insert(anyString(),any(Object[].class));
 }

 @Test void scheduledProductCannotBeExchangedWhenDatabaseTimeIsBeforeLaunch(){
  MybatisDatabase db=mock(MybatisDatabase.class);long uid=7L,pid=9L;
  when(db.queryForList(startsWith("select * from orders where user_id=#{} and idempotency_key=#{}"),any(Object[].class))).thenReturn(List.of());
  when(db.queryForMap(startsWith("select * from products where id=#{} and status in"),eq(pid))).thenReturn(Map.of("id",pid,"status","SCHEDULED","publish_at",Timestamp.valueOf(LocalDateTime.now().minusSeconds(1))));
  when(db.queryForObject(contains("publish_at is null or publish_at>now()"),eq(Integer.class),eq(pid))).thenReturn(1);
  PlatformService service=new PlatformService(db,new ObjectMapper(),"coupon-test-secret-long-enough");

  BusinessException error=assertThrows(BusinessException.class,()->service.exchange(uid,pid,"scheduled-request"));

  assertEquals("PRODUCT_NOT_STARTED",error.code);
  verify(db,never()).queryForMap("select * from users where id=#{} for update",uid);
 }
}
