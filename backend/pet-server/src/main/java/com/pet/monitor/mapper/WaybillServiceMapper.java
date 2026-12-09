package com.pet.monitor.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.pet.monitor.domain.entity.WaybillServiceItem;
import org.apache.ibatis.annotations.Mapper;

/** 运单服务明细 */
@Mapper
public interface WaybillServiceMapper extends BaseMapper<WaybillServiceItem> {
}
