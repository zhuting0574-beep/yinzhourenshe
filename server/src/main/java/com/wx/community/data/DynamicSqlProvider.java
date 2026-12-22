package com.wx.community.data;

public final class DynamicSqlProvider {
    private DynamicSqlProvider() {
    }

    public static String statement(BoundSql command) {
        return command.getStatement();
    }
}
