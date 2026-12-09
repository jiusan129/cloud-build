package com.pet.monitor.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.pet.monitor.domain.dto.WaybillFlat;
import com.pet.monitor.domain.entity.Waybill;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface WaybillMapper extends BaseMapper<Waybill> {

    /**
     * 运单平铺查询（列表、详情、环境曲线、ETA 共用）
     *
     * @param page     传 Page 时由分页插件补 LIMIT 并自动 count；传 null 返回全量
     * @param ownerId  客户端只能看自己的单
     * @param driverId 司机只能看派给自己的单
     * @param status   状态筛选，null 表示全部
     * @param key      id 或运单号，详情页用
     * @param keyword  关键字：运单号 / 宠物名 / 收货城市
     */
    List<WaybillFlat> selectFlat(Page<WaybillFlat> page,
                                 @Param("ownerId") Long ownerId,
                                 @Param("driverId") Long driverId,
                                 @Param("status") String status,
                                 @Param("key") String key,
                                 @Param("keyword") String keyword);
}
