package com.wx.community.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wx.community.api.BusinessException;
import org.junit.jupiter.api.Test;
import com.wx.community.data.MybatisDatabase;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PlatformServiceProfileTest {
    private static final long USER_ID = 23L;
    private static final String PROFILE_SQL = "select id,nickname,avatar_url,phone,points,status,created_at,real_name,gender,birth_date,grade_year,graduation_school,major_direction,city,profile_rewarded from users where id=#{}";

    @Test
    void firstWechatLoginAwardsRegistrationPointsWithoutPhone() {
        MybatisDatabase db = mock(MybatisDatabase.class);
        long userId = 77L;
        Map<String, Object> profile = basicProfile(userId, 100);

        when(db.queryForList("select * from users where openid=#{} for update", "wx-openid")).thenReturn(List.of());
        when(db.insert(startsWith("insert into users"), any(Object[].class))).thenReturn(userId);
        when(db.queryForObject("select count(*) from point_logs where idempotency_key=#{}", Integer.class, "register:" + userId)).thenReturn(0);
        when(db.queryForMap("select id from users where id=#{} for update", userId)).thenReturn(Map.of("id", userId));
        when(db.queryForObject("select points from users where id=#{}", Integer.class, userId)).thenReturn(100);
        when(db.insert(startsWith("insert into point_logs"), any(Object[].class))).thenReturn(901L);
        when(db.queryForList(startsWith("select * from point_lots where user_id=#{}"), eq(userId))).thenReturn(List.of());
        when(db.queryForMap(PROFILE_SQL, userId)).thenReturn(profile);

        Map<String, Object> actual = new PlatformService(db, new ObjectMapper(), "profile-test-secret")
                .createOrUpdateUser("wx-openid", null, null, null);

        assertEquals(100, actual.get("points"));
        verify(db).update("update users set points=points+#{} where id=#{}", 100, userId);
        verify(db).insert(startsWith("insert into point_logs"), eq(userId), eq(100), eq(100), eq("REGISTER"),
                eq("首次注册小程序"), eq("USER"), eq(String.valueOf(userId)), eq("register:" + userId),
                isNull(), any());
    }

    @Test
    void returningWechatLoginBackfillsMissingRegistrationPointsWithoutPhone() {
        MybatisDatabase db = mock(MybatisDatabase.class);
        long userId = 78L;
        when(db.queryForList("select * from users where openid=#{} for update", "existing-openid"))
                .thenReturn(List.of(Map.of("id", userId, "openid", "existing-openid")));
        when(db.queryForObject("select count(*) from point_logs where idempotency_key=#{}", Integer.class, "register:" + userId)).thenReturn(0);
        when(db.queryForMap("select id from users where id=#{} for update", userId)).thenReturn(Map.of("id", userId));
        when(db.queryForObject("select points from users where id=#{}", Integer.class, userId)).thenReturn(100);
        when(db.insert(startsWith("insert into point_logs"), any(Object[].class))).thenReturn(902L);
        when(db.queryForList(startsWith("select * from point_lots where user_id=#{}"), eq(userId))).thenReturn(List.of());
        when(db.queryForMap(PROFILE_SQL, userId)).thenReturn(basicProfile(userId, 100));

        Map<String, Object> actual = new PlatformService(db, new ObjectMapper(), "profile-test-secret")
                .createOrUpdateUser("existing-openid", null, null, null);

        assertEquals(100, actual.get("points"));
        verify(db).update("update users set points=points+#{} where id=#{}", 100, userId);
    }

    private static Map<String, Object> basicProfile(long userId, int points) {
        Map<String, Object> profile = new HashMap<>();
        profile.put("id", userId);
        profile.put("nickname", null);
        profile.put("avatar_url", null);
        profile.put("phone", null);
        profile.put("points", points);
        profile.put("status", "ACTIVE");
        profile.put("created_at", null);
        profile.put("real_name", null);
        profile.put("gender", null);
        profile.put("birth_date", null);
        profile.put("grade_year", null);
        profile.put("graduation_school", null);
        profile.put("major_direction", null);
        profile.put("city", null);
        profile.put("profile_rewarded", false);
        return profile;
    }

    @Test
    void rejectsFutureBirthDate() {
        MybatisDatabase db = mock(MybatisDatabase.class);
        when(db.queryForMap("select * from users where id=#{} for update", USER_ID)).thenReturn(Map.of("id", USER_ID));
        PlatformService service = new PlatformService(db, new ObjectMapper(), "profile-test-secret");

        Map<String, Object> details = new HashMap<>();
        details.put("birthDate", LocalDate.now().plusDays(1).toString());
        BusinessException error = assertThrows(BusinessException.class, () -> service.updateProfileDetails(USER_ID, details));

        assertEquals("INVALID_BIRTH_DATE", error.code);
        verify(db, never()).update(startsWith("update users set real_name"), any(Object[].class));
    }

    @Test
    void grantsCompleteProfileRewardOnceWithIdempotencyKey() {
        MybatisDatabase db = mock(MybatisDatabase.class);
        Map<String, Object> current = Map.of("id", USER_ID, "profile_rewarded", false);
        Map<String, Object> result = new HashMap<>();
        result.put("id", USER_ID);
        result.put("real_name", "张三");
        result.put("gender", "男");
        result.put("birth_date", java.sql.Date.valueOf("1996-05-10"));
        result.put("grade_year", 2014);
        result.put("phone", "13800000000");
        result.put("graduation_school", "宁波大学");
        result.put("major_direction", "计算机");
        result.put("city", "宁波");
        result.put("profile_rewarded", true);
        result.put("points", 100);

        when(db.queryForMap("select * from users where id=#{} for update", USER_ID)).thenReturn(current, Map.of("id", USER_ID));
        when(db.queryForMap(PROFILE_SQL, USER_ID)).thenReturn(result);
        when(db.queryForList(startsWith("select * from point_lots where user_id=#{}"), eq(USER_ID))).thenReturn(List.of());
        when(db.queryForObject("select count(*) from point_logs where idempotency_key=#{}", Integer.class, "profile:" + USER_ID)).thenReturn(0);
        when(db.queryForObject("select points from users where id=#{}", Integer.class, USER_ID)).thenReturn(100);
        when(db.update(anyString(), any(Object[].class))).thenReturn(1);
        when(db.insert(anyString(), any(Object[].class))).thenReturn(88L);

        PlatformService service = new PlatformService(db, new ObjectMapper(), "profile-test-secret");
        Map<String, Object> details = Map.of(
                "realName", "张三",
                "gender", "男",
                "birthDate", "1996-05-10",
                "gradeYear", 2014,
                "phone", "13800000000",
                "graduationSchool", "宁波大学",
                "majorDirection", "计算机",
                "city", "宁波");

        Map<String, Object> actual = service.updateProfileDetails(USER_ID, details);

        assertEquals(true, actual.get("profileComplete"));
        assertEquals("男", actual.get("gender"));
        assertEquals(true, actual.get("profileRewarded"));
        assertEquals(true, actual.get("rewardGranted"));
        verify(db).queryForObject("select count(*) from point_logs where idempotency_key=#{}", Integer.class, "profile:" + USER_ID);
        verify(db).update(startsWith("update users set points=points+#{}"), eq(100), eq(USER_ID));
    verify(db).update("update users set profile_rewarded=true where id=#{}", USER_ID);
    }

    @Test
    void blankNicknameAndAvatarDoNotEraseExistingWechatProfile() {
        MybatisDatabase db = mock(MybatisDatabase.class);
        Map<String, Object> current = new HashMap<>();
        current.put("id", USER_ID);
        current.put("nickname", "微信昵称");
        current.put("avatar_url", "https://example.com/avatar.png");
        current.put("profile_rewarded", true);
        Map<String, Object> result = new HashMap<>(current);
        result.put("real_name", null);
        result.put("birth_date", null);
        result.put("grade_year", null);
        result.put("graduation_school", null);
        result.put("major_direction", null);
        result.put("city", null);
        result.put("profile_complete", false);

        when(db.queryForMap("select * from users where id=#{} for update", USER_ID)).thenReturn(current);
        when(db.queryForMap(PROFILE_SQL, USER_ID)).thenReturn(result);
        when(db.queryForList(startsWith("select * from point_lots where user_id=#{}"), eq(USER_ID))).thenReturn(List.of());

        PlatformService service = new PlatformService(db, new ObjectMapper(), "profile-test-secret");
        service.updateProfileDetails(USER_ID, Map.of("nickname", "", "avatarUrl", ""));

        verify(db).update("update users set nickname=#{},avatar_url=#{},gender=#{},real_name=#{},birth_date=#{},grade_year=#{},graduation_school=#{},major_direction=#{},city=#{},phone=#{} where id=#{}",
                "微信昵称", "https://example.com/avatar.png", null, null, null, null, null, null, null, null, USER_ID);
    }

    @Test
    void existingPhoneReusesOriginalAccountAndDoesNotGrantRegistrationPointsAgain() {
        MybatisDatabase db = mock(MybatisDatabase.class);
        Map<String, Object> current = Map.of("id", USER_ID, "openid", "new-wechat-openid");
        Map<String, Object> existing = new HashMap<>();
        existing.put("id", 99L);
        existing.put("openid", "old-wechat-openid");
        existing.put("phone", "13800000000");
        existing.put("nickname", "原账号昵称");
        existing.put("avatar_url", "https://example.com/original.png");

        Map<String, Object> profile = new HashMap<>(existing);
        profile.put("points", 320);
        profile.put("status", "ACTIVE");
        profile.put("created_at", null);
        profile.put("real_name", "原账号实名");
        profile.put("birth_date", java.sql.Date.valueOf("1996-05-10"));
        profile.put("grade_year", 2014);
        profile.put("gender", "男");
        profile.put("graduation_school", "宁波大学");
        profile.put("major_direction", "计算机");
        profile.put("city", "宁波");
        profile.put("profile_rewarded", true);

        when(db.queryForMap("select * from users where id=#{} for update", USER_ID)).thenReturn(current);
        when(db.queryForList(startsWith("select * from users where phone=#{}"), any(Object[].class)))
                .thenReturn(List.of(existing));
        when(db.queryForList(startsWith("select * from point_lots"), any(Object[].class))).thenReturn(List.of());
        when(db.queryForMap(PROFILE_SQL, 99L)).thenReturn(profile);
        when(db.queryForObject("select count(*) from point_logs where idempotency_key=#{}", Integer.class,
                "register:99")).thenReturn(1);

        PlatformService service = new PlatformService(db, new ObjectMapper(), "profile-test-secret");

        Map<String, Object> actual = service.bindPhone(USER_ID, "13800000000");

        assertEquals(99L, actual.get("id"));
        assertEquals("原账号昵称", actual.get("nickname"));
        assertEquals("https://example.com/original.png", actual.get("avatar_url"));
        assertEquals(320, actual.get("points"));
        assertEquals(true, actual.get("phoneAlreadyRegistered"));
        verify(db).update(startsWith("update users set openid=#{}"), startsWith("unlinked:23:"), eq(USER_ID));
        verify(db).update("update users set openid=#{},phone=#{} where id=#{}", "new-wechat-openid", "13800000000", 99L);
        verify(db, never()).update(startsWith("update users set points="), any(Object[].class));
    }
}
