package com.pet.monitor.support;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.pet.monitor.domain.entity.AlarmRecord;
import com.pet.monitor.domain.entity.AlarmRule;
import com.pet.monitor.domain.entity.EnvSample;
import com.pet.monitor.domain.entity.EtaPrediction;
import com.pet.monitor.domain.entity.Message;
import com.pet.monitor.domain.entity.PetProfile;
import com.pet.monitor.domain.entity.ServiceItem;
import com.pet.monitor.domain.entity.StopPoint;
import com.pet.monitor.domain.entity.SysConfig;
import com.pet.monitor.domain.entity.SysUser;
import com.pet.monitor.domain.entity.TrackPoint;
import com.pet.monitor.domain.entity.UserAddress;
import com.pet.monitor.domain.entity.Waybill;
import com.pet.monitor.domain.entity.WaybillEvent;
import com.pet.monitor.domain.entity.WaybillRoute;
import com.pet.monitor.domain.entity.WaybillServiceItem;
import org.apache.ibatis.builder.MapperBuilderAssistant;

/**
 * 纯单测（不起 Spring 容器）用到的 MyBatis-Plus 元数据预热。
 *
 * <p>{@code Wrappers.lambdaQuery().eq(Waybill::getStatus, ...)} 里的方法引用要翻译成
 * 真实列名（{@code status}），这靠 MyBatis-Plus 启动时扫描实体建的 lambda 缓存。
 * 缓存平时由 Spring Boot 的自动配置在容器启动时建好，但纯 Mockito 单测没有容器，
 * 于是第一次用到 {@code lambdaUpdate().set(...)} 就抛
 * {@code can not find lambda cache for this entity}。
 *
 * <p>这里手动把用到的实体注册一遍，等价于容器启动时那次扫描。
 * 它只建「实体 → 列名」的映射，不连数据库，所以单测依然是零外部依赖。
 */
public final class MybatisLambdaCache {

    private static boolean initialized;

    private MybatisLambdaCache() {
    }

    /** 幂等：多个测试类都调一遍也只初始化一次 */
    public static synchronized void warmUp() {
        if (initialized) {
            return;
        }
        MapperBuilderAssistant assistant =
                new MapperBuilderAssistant(new MybatisConfiguration(), "");
        for (Class<?> entity : new Class<?>[]{
                Waybill.class, WaybillEvent.class, WaybillServiceItem.class, WaybillRoute.class,
                TrackPoint.class, EnvSample.class, StopPoint.class, EtaPrediction.class,
                PetProfile.class, ServiceItem.class, UserAddress.class,
                SysUser.class, SysConfig.class,
                AlarmRecord.class, AlarmRule.class, Message.class}) {
            TableInfoHelper.initTableInfo(assistant, entity);
        }
        initialized = true;
    }
}
