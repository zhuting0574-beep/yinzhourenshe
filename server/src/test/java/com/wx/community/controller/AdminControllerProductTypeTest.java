package com.wx.community.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wx.community.api.BusinessException;
import com.wx.community.security.TokenService;
import com.wx.community.service.HtmlSanitizer;
import com.wx.community.service.PlatformService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import com.wx.community.data.MybatisDatabase;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.List;
import java.util.HashMap;
import java.util.Map;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AdminControllerProductTypeTest {
 @ParameterizedTest
 @ValueSource(strings={"METRO_COUPON","COFFEE_COUPON","BARCODE_COUPON"})
 void acceptsUnlimitedCouponClaimsAndSelectedPeriod(String type){
  MybatisDatabase db=mock(MybatisDatabase.class);
  when(db.insert(startsWith("insert into products"),any(Object[].class))).thenReturn(12L);
  when(db.queryForMap("select * from products where id=#{}",12L)).thenReturn(Map.of("id",12L));
  Map<String,Object> body=new HashMap<>(Map.of("name","限领测试","coverUrl","/uploads/test.png","pointsCost",0,"productType",type,"perUserLimit",0,"claimPeriod","QUARTERLY"));
  controller(db).product(body);
  ArgumentCaptor<Object[]> values=ArgumentCaptor.forClass(Object[].class);
  verify(db).insert(startsWith("insert into products"),values.capture());
  assertEquals(0,values.getValue()[9]);assertEquals("QUARTERLY",values.getValue()[10]);
 }

 @ParameterizedTest
 @ValueSource(strings={"-1","1.5","abc"})
 void rejectsInvalidCouponClaimLimits(String limit){
  MybatisDatabase db=mock(MybatisDatabase.class);
  Map<String,Object> body=new HashMap<>(Map.of("pointsCost",0,"productType","METRO_COUPON","perUserLimit",limit,"claimPeriod","DAILY"));
  assertThrows(BusinessException.class,()->controller(db).product(body));
  verify(db,never()).insert(anyString(),any(Object[].class));
 }

 @Test void rejectsUnknownClaimPeriods(){
  MybatisDatabase db=mock(MybatisDatabase.class);
  Map<String,Object> body=new HashMap<>(Map.of("pointsCost",0,"productType","METRO_COUPON","perUserLimit",1,"claimPeriod","HOURLY"));
  assertEquals("INVALID_CLAIM_PERIOD",assertThrows(BusinessException.class,()->controller(db).product(body)).code);
  verify(db,never()).insert(anyString(),any(Object[].class));
 }

 @Test void listsExistingCouponCodesForProductEditing(){
  MybatisDatabase db=mock(MybatisDatabase.class);
  List<Map<String,Object>> codes=List.of(Map.of("id",1L,"code_value","CODE-001","status","AVAILABLE"));
  when(db.queryForObject("select count(*) from products where id=#{}",Integer.class,9L)).thenReturn(1);
  when(db.queryForList(contains("from product_coupon_codes"),eq(9L))).thenReturn(codes);

  assertEquals(codes,controller(db).productCouponCodes(9L).data());
 }

 @Test void acceptsZeroPointsCostForProducts(){
  MybatisDatabase db=mock(MybatisDatabase.class);
  when(db.insert(startsWith("insert into products"),any(Object[].class))).thenReturn(12L);
  when(db.queryForMap("select * from products where id=#{}",12L)).thenReturn(Map.of("id",12L,"points_cost",0));

  Map<String,Object> body=new HashMap<>();
  body.put("name","免费商品");body.put("coverUrl","/uploads/free.png");body.put("pointsCost",0);body.put("status","ON_SALE");
  controller(db).product(body);

  ArgumentCaptor<Object[]> values=ArgumentCaptor.forClass(Object[].class);
  verify(db).insert(startsWith("insert into products"),values.capture());
  assertEquals(0,((Number)values.getValue()[4]).intValue());
 }

 @Test void acceptsPrintableBarcodeCouponCodes(){
  MybatisDatabase db=mock(MybatisDatabase.class);
  when(db.queryForMap(contains("from products"),eq(9L))).thenReturn(Map.of("product_type","BARCODE_COUPON"));
  when(db.queryForObject(contains("product_coupon_codes"),eq(Integer.class),eq(9L),eq("ABC-123456"))).thenReturn(0);

  controller(db).addCouponCodes(9L,Map.of("codes",List.of("ABC-123456")));

  verify(db).update(startsWith("insert into product_coupon_codes"),eq(9L),eq("ABC-123456"));
 }

 @Test void rejectsBarcodeValuesThatCannotBeRendered(){
  MybatisDatabase db=mock(MybatisDatabase.class);
  when(db.queryForMap(contains("from products"),eq(9L))).thenReturn(Map.of("product_type","BARCODE_COUPON"));

  BusinessException error=assertThrows(BusinessException.class,()->controller(db).addCouponCodes(9L,Map.of("codes",List.of("中文券码"))));

  assertEquals("INVALID_BARCODE_CODE",error.code);
  verify(db,never()).update(startsWith("insert into product_coupon_codes"),any(Object[].class));
 }

 @Test void rejectsDuplicateCouponCodesWithinOneSave(){
  MybatisDatabase db=mock(MybatisDatabase.class);
  when(db.queryForMap(contains("from products"),eq(9L))).thenReturn(Map.of("product_type","COFFEE_COUPON"));
  when(db.queryForObject(contains("product_coupon_codes"),eq(Integer.class),eq(9L),eq("CODE-001"))).thenReturn(0);

  BusinessException error=assertThrows(BusinessException.class,()->controller(db).addCouponCodes(9L,Map.of("codes",List.of("CODE-001","code-001"))));

  assertEquals("DUPLICATE_COUPON_CODE",error.code);
  verify(db,never()).update(startsWith("insert into product_coupon_codes"),any(Object[].class));
 }

 @Test void deletesOnlyAvailableCouponCode(){
  MybatisDatabase db=mock(MybatisDatabase.class);
  when(db.queryForObject("select count(*) from products where id=#{}",Integer.class,9L)).thenReturn(1);
  when(db.queryForList(contains("where id=#{} and product_id=#{} for update"),eq(3L),eq(9L))).thenReturn(List.of(Map.of("id",3L,"status","AVAILABLE")));
  when(db.update(contains("delete from product_coupon_codes"),eq(3L),eq(9L))).thenReturn(1);

  Map<?,?> result=(Map<?,?>)controller(db).deleteCouponCode(9L,3L).data();
  assertEquals(Boolean.TRUE,result.get("deleted"));
  verify(db).update(contains("delete from product_coupon_codes"),eq(3L),eq(9L));
 }

 @Test void rejectsDeletingAssignedCouponCode(){
  MybatisDatabase db=mock(MybatisDatabase.class);
  when(db.queryForObject("select count(*) from products where id=#{}",Integer.class,9L)).thenReturn(1);
  when(db.queryForList(contains("where id=#{} and product_id=#{} for update"),eq(3L),eq(9L))).thenReturn(List.of(Map.of("id",3L,"status","ASSIGNED")));

  BusinessException error=assertThrows(BusinessException.class,()->controller(db).deleteCouponCode(9L,3L));

  assertEquals("COUPON_ASSIGNED",error.code);
  verify(db,never()).update(contains("delete from product_coupon_codes"),any(Object[].class));
 }

 private AdminController controller(MybatisDatabase db){
  return new AdminController(db,mock(PlatformService.class),mock(TokenService.class),mock(PasswordEncoder.class),new ObjectMapper(),new HtmlSanitizer());
 }
}
