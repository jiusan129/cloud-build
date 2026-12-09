package com.pet.monitor.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.pet.monitor.domain.dto.AlarmFlat;
import com.pet.monitor.domain.entity.AlarmRecord;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface AlarmRecordMapper extends BaseMapper<AlarmRecord> {

    /**
     * 告警平铺查询（列表与详情共用）
     *
     * @param level    严重程度筛选
     * @param handled  是否已处理；null 表示不限
     * @param ownerId  客户端只能看自己运单的告警
     * @param driverId 司机只能看自己承运运单的告警
     * @param id       详情页按主键取单条，比「查全量再过滤」少一次无谓扫描
     */
    List<AlarmFlat> selectFlat(@Param("level") String level,
                               @Param("handled") Boolean handled,
                               @Param("ownerId") Long ownerId,
                               @Param("driverId") Long driverId,
                               @Param("id") Long id);
}
