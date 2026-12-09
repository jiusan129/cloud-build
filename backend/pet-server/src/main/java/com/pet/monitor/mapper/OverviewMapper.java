package com.pet.monitor.mapper;

import com.pet.monitor.domain.dto.AdminOverview;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

/**
 * 统计类只读查询。
 *
 * <p>这里不放任何单表 CRUD —— 那些走 MyBatis-Plus 的 BaseMapper；
 * 本接口只承载「跨表聚合、一次取一行」的看板查询，实现全在视图 v_admin_overview 里，
 * 目的就是把口径从 Java 挪到 SQL，让「页面显示什么」和「SQL 查什么」只维护一处。
 */
@Mapper
public interface OverviewMapper {

    @Select("SELECT * FROM v_admin_overview")
    AdminOverview overview();
}
