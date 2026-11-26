package com.wx.community.data;

import org.apache.ibatis.annotations.InsertProvider;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.SelectProvider;
import org.apache.ibatis.annotations.UpdateProvider;

import java.util.List;
import java.util.Map;

@Mapper
public interface DynamicSqlMapper {
    @SelectProvider(type = DynamicSqlProvider.class, method = "statement")
    List<Map<String, Object>> select(BoundSql command);

    @UpdateProvider(type = DynamicSqlProvider.class, method = "statement")
    int update(BoundSql command);

    @InsertProvider(type = DynamicSqlProvider.class, method = "statement")
    @Options(useGeneratedKeys = true, keyProperty = "generatedKey", keyColumn = "id")
    int insert(BoundSql command);
}
