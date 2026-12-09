package com.pet.monitor.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.pet.monitor.domain.entity.TrackPoint;
import org.apache.ibatis.annotations.Mapper;

/** 轨迹点 */
@Mapper
public interface TrackPointMapper extends BaseMapper<TrackPoint> {
}
