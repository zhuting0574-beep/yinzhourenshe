package com.wx.community.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wx.community.data.MybatisDatabase;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

class WechatQuestionnaireLinkServiceTest {
 @Test
 void questionnaireCodeOpensTheRequestedQuestionnairePageDirectly(){
  WechatQuestionnaireLinkService service=new WechatQuestionnaireLinkService(mock(MybatisDatabase.class),new ObjectMapper(),"app-id","secret","release","https://www.yinlinpai.com");
  Map<String,Object> request=service.miniProgramCodeRequest(27L);
  assertEquals("pages/questionnaire/questionnaire",request.get("page"));
  assertEquals("questionnaire=27",request.get("scene"));
  assertEquals(false,request.get("check_path"));
 }

 @ParameterizedTest
 @ValueSource(ints={40001,40014,42001})
 void recognizesWechatExpiredOrInvalidAccessTokens(int code){
  assertTrue(WechatQuestionnaireLinkService.staleTokenCode(code));
 }

 @ParameterizedTest
 @ValueSource(ints={0,40003,40165,45009})
 void doesNotRetryNonTokenWechatErrors(int code){
  assertFalse(WechatQuestionnaireLinkService.staleTokenCode(code));
 }
}
