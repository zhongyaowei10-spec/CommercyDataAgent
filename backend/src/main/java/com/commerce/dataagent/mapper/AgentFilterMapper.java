package com.commerce.dataagent.mapper;

import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface AgentFilterMapper {
    @Select("SELECT id FROM categories WHERE name=#{name} LIMIT 2")
    List<Long> categories(@Param("name") String name);
    @Select("SELECT id FROM skus WHERE name=#{name} OR sku_code=#{name} LIMIT 2")
    List<Long> skus(@Param("name") String name);
    @Select("SELECT EXISTS(SELECT 1 FROM categories WHERE id=#{id})")
    boolean categoryExists(@Param("id") long id);
    @Select("SELECT EXISTS(SELECT 1 FROM skus WHERE id=#{id})")
    boolean skuExists(@Param("id") long id);
}
