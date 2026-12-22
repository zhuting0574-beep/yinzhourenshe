package com.wx.community.data;

import org.junit.jupiter.api.Test;
import org.springframework.dao.EmptyResultDataAccessException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class MybatisDatabaseTest {
    private final MybatisDatabase database = new MybatisDatabase(mock(DynamicSqlMapper.class));

    @Test
    void convertsSequentialMarkersToMybatisBindings() {
        BoundSql bound = database.bind("select * from users where id=#{} and status=#{}", 7L, "ACTIVE");

        assertEquals("select * from users where id=#{params.p0} and status=#{params.p1}", bound.getStatement());
        assertEquals(7L, bound.getParams().get("p0"));
        assertEquals("ACTIVE", bound.getParams().get("p1"));
    }

    @Test
    void rejectsQuestionMarkPlaceholders() {
        String forbiddenSql = "select * from users where id=" + Character.toString(63);
        assertThrows(IllegalArgumentException.class, () -> database.bind(forbiddenSql, 7L));
    }

    @Test
    void rejectsMissingAndExtraArguments() {
        assertThrows(IllegalArgumentException.class, () -> database.bind("select * from users where id=#{}"));
        assertThrows(IllegalArgumentException.class, () -> database.bind("select * from users", 7L));
    }

    @Test
    void returnsNullWhenScalarColumnIsNull() {
        DynamicSqlMapper mapper = mock(DynamicSqlMapper.class);
        when(mapper.select(any())).thenReturn(java.util.Collections.singletonList(java.util.Collections.singletonMap("phone", null)));

        assertEquals(null, new MybatisDatabase(mapper).queryForObject("select phone from users where id=#{}", Object.class, 99L));
    }

    @Test
    void treatsNullMapperRowsAsNoResult() {
        DynamicSqlMapper mapper = mock(DynamicSqlMapper.class);
        when(mapper.select(any())).thenReturn(null);

        assertThrows(EmptyResultDataAccessException.class,
                () -> new MybatisDatabase(mapper).queryForObject("select phone from users where id=#{}", Object.class, 99L));
    }
}
