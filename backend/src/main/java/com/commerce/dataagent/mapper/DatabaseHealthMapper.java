package com.commerce.dataagent.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface DatabaseHealthMapper {

    @Select("SELECT 1")
    int ping();

    @Select("SELECT extversion FROM pg_catalog.pg_extension WHERE extname='vector'")
    String vectorVersion();
}
