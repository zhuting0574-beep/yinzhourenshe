package com.wx.community.data;

import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.dao.IncorrectResultSizeDataAccessException;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

@Repository
public class MybatisDatabase {
    private static final String BIND_MARKER = "#{}";

    private final DynamicSqlMapper mapper;

    public MybatisDatabase(DynamicSqlMapper mapper) {
        this.mapper = mapper;
    }

    public List<Map<String, Object>> queryForList(String sql, Object... args) {
        return mapper.select(bind(sql, args));
    }

    public Map<String, Object> queryForMap(String sql, Object... args) {
        List<Map<String, Object>> rows = queryForList(sql, args);
        if (rows == null || rows.isEmpty()) {
            throw new EmptyResultDataAccessException(1);
        }
        if (rows.size() != 1) {
            throw new IncorrectResultSizeDataAccessException(1, rows.size());
        }
        return rows.get(0);
    }

    public <T> T queryForObject(String sql, Class<T> requiredType, Object... args) {
        return scalar(queryForMap(sql, args), requiredType);
    }

    public <T> T queryForObject(String sql, Object[] args, Class<T> requiredType) {
        return queryForObject(sql, requiredType, args);
    }

    public int update(String sql, Object... args) {
        return mapper.update(bind(sql, args));
    }

    public Long insert(String sql, Object... args) {
        BoundSql command = bind(sql, args);
        mapper.insert(command);
        return Objects.requireNonNull(command.getGeneratedKey(), "数据库未返回新增记录主键");
    }

    public String bindings(int count) {
        if (count < 1) {
            throw new IllegalArgumentException("绑定参数数量必须大于 0");
        }
        return IntStream.range(0, count).mapToObj(index -> BIND_MARKER).collect(Collectors.joining(","));
    }

    BoundSql bind(String sql, Object... args) {
        Objects.requireNonNull(sql, "SQL 不能为空");
        if (sql.indexOf('?') >= 0) {
            throw new IllegalArgumentException("SQL 禁止使用问号占位符，请使用 MyBatis #{} 绑定标记");
        }
        Object[] values = args == null ? new Object[0] : args;
        StringBuilder statement = new StringBuilder(sql.length() + values.length * 16);
        Map<String, Object> params = new LinkedHashMap<>();
        int start = 0;
        int index = 0;
        int marker;
        while ((marker = sql.indexOf(BIND_MARKER, start)) >= 0) {
            statement.append(sql, start, marker);
            String name = "p" + index;
            statement.append("#{params.").append(name).append('}');
            if (index >= values.length) {
                throw new IllegalArgumentException("SQL 绑定参数不足，第 " + (index + 1) + " 个参数未提供");
            }
            params.put(name, values[index]);
            index++;
            start = marker + BIND_MARKER.length();
        }
        statement.append(sql, start, sql.length());
        if (index != values.length) {
            throw new IllegalArgumentException("SQL 绑定参数数量不一致：需要 " + index + " 个，实际提供 " + values.length + " 个");
        }
        return new BoundSql(statement.toString(), params);
    }

    @SuppressWarnings("unchecked")
    private <T> T scalar(Map<String, Object> row, Class<T> requiredType) {
        Object value = row == null || row.isEmpty() ? null : row.values().iterator().next();
        if (value == null || requiredType == Object.class || requiredType.isInstance(value)) {
            return (T) value;
        }
        if (value instanceof Number number) {
            if (requiredType == Integer.class) return (T) Integer.valueOf(number.intValue());
            if (requiredType == Long.class) return (T) Long.valueOf(number.longValue());
            if (requiredType == Double.class) return (T) Double.valueOf(number.doubleValue());
            if (requiredType == Float.class) return (T) Float.valueOf(number.floatValue());
            if (requiredType == Short.class) return (T) Short.valueOf(number.shortValue());
            if (requiredType == Byte.class) return (T) Byte.valueOf(number.byteValue());
            if (requiredType == BigDecimal.class) return (T) new BigDecimal(number.toString());
            if (requiredType == BigInteger.class) return (T) BigInteger.valueOf(number.longValue());
            if (requiredType == Number.class) return (T) number;
        }
        if (requiredType == String.class) {
            return (T) String.valueOf(value);
        }
        throw new IllegalArgumentException("无法将查询结果 " + value.getClass().getName() + " 转换为 " + requiredType.getName());
    }
}
