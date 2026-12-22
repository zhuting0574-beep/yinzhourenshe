package com.wx.community.data;

import java.util.LinkedHashMap;
import java.util.Map;

public final class BoundSql {
    private final String statement;
    private final Map<String, Object> params;
    private Long generatedKey;

    BoundSql(String statement, Map<String, Object> params) {
        this.statement = statement;
        this.params = new LinkedHashMap<>(params);
    }

    public String getStatement() {
        return statement;
    }

    public Map<String, Object> getParams() {
        return params;
    }

    public Long getGeneratedKey() {
        return generatedKey;
    }

    public void setGeneratedKey(Long generatedKey) {
        this.generatedKey = generatedKey;
    }
}
