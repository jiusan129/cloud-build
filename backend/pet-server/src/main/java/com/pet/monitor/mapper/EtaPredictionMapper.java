package com.pet.monitor.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.pet.monitor.domain.entity.EtaPrediction;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;

@Mapper
public interface EtaPredictionMapper extends BaseMapper<EtaPrediction> {

    /**
     * 签收后回填预测误差。
     * 用一条 SQL 批量回填整单的历史预测，比逐条 select + updateById 少 n 次往返；
     * 只填 mae_min 为空的行，重复调用不会把已有误差覆盖掉。
     *
     * 外面那层 LEAST 是兜底：误差列曾经是 DECIMAL(5,2)（上限 999.99 分钟），
     * 一条隔天才签收的单误差 1264 分钟就把整批 update 撑爆，
     * 结果是 ETA 任务整轮失败、所有单的误差都回填不上。现在列放宽到 DECIMAL(8,2)，
     * 同时把单行误差夹在上限内 —— 一条脏数据不该毒死整批回填。
     */
    @Update("UPDATE eta_prediction "
            + "SET mae_min = LEAST(ABS(TIMESTAMPDIFF(MINUTE, eta_time, #{deliveredAt})), 999999.99) "
            + "WHERE waybill_id = #{waybillId} AND mae_min IS NULL")
    int backfillMae(@Param("waybillId") Long waybillId, @Param("deliveredAt") LocalDateTime deliveredAt);
}
