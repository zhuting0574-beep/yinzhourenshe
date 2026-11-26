package com.wx.community.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wx.community.data.MybatisDatabase;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.HashMap;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PlatformServiceMiniPaginationTest {
 @Test void activityPageUsesFiveRowsAndReturnsHasMore(){
  MybatisDatabase db=mock(MybatisDatabase.class);
  when(db.queryForObject(anyString(),eq(Long.class),any())).thenReturn(20L);
  when(db.queryForList(anyString(),any(Object[].class))).thenReturn(List.of(Map.of("id",6L)));
  PlatformService service=new PlatformService(db,new ObjectMapper(),"pagination-test-secret-long-enough");

  Map<String,Object> result=service.activityPage(42L,2);

  assertEquals(20L,result.get("total"));
  assertEquals(2,result.get("page"));
  assertEquals(5,result.get("pageSize"));
  assertEquals(true,result.get("hasMore"));
  ArgumentCaptor<Object[]> activityArgs=ArgumentCaptor.forClass(Object[].class);
  verify(db).queryForList(contains("limit #{} offset #{}"),activityArgs.capture());
  assertEquals(42L,activityArgs.getValue()[0]);
  assertEquals(5,activityArgs.getValue()[1]);
  assertEquals(5,activityArgs.getValue()[2]);
 }

 @Test void productPageUsesTenRowsAndReturnsHasMore(){
  MybatisDatabase db=mock(MybatisDatabase.class);
  when(db.queryForObject(anyString(),eq(Long.class))).thenReturn(25L);
  Map<String,Object> row=new HashMap<>(); row.put("id",3L); row.put("status","ON_SALE"); row.put("publish_at",null);
  when(db.queryForList(anyString(),any(Object[].class))).thenReturn(List.of(row));
  PlatformService service=new PlatformService(db,new ObjectMapper(),"pagination-test-secret-long-enough");

  Map<String,Object> result=service.productPage(2);

  assertEquals(25L,result.get("total"));
  assertEquals(2,result.get("page"));
  assertEquals(10,result.get("pageSize"));
  assertEquals(true,result.get("hasMore"));
  ArgumentCaptor<Object[]> productArgs=ArgumentCaptor.forClass(Object[].class);
  verify(db).queryForList(contains("limit #{} offset #{}"),productArgs.capture());
  assertEquals(10,productArgs.getValue()[0]);
  assertEquals(10,productArgs.getValue()[1]);
 }
}
