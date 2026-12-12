package com.commerce.dataagent.mapper;

import com.commerce.dataagent.domain.dto.OrderEventType;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface OrderLifecycleMapper {

    @Select("""
            SELECT EXISTS(SELECT 1 FROM order_events WHERE order_id = #{id} AND event_type = #{type})
            """)
    boolean hasEvent(@Param("id") long id, @Param("type") OrderEventType type);

}
