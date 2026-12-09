package com.pet.monitor.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.pet.monitor.auth.LoginUser;
import com.pet.monitor.auth.UserContext;
import com.pet.monitor.common.BizException;
import com.pet.monitor.domain.dto.AddressSaveRequest;
import com.pet.monitor.domain.entity.UserAddress;
import com.pet.monitor.mapper.UserAddressMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.regex.Pattern;

/**
 * 用户地址簿。
 *
 * 「默认地址」是排他状态：设一个默认就必须把其余的清掉，
 * 否则列表里会出现两个默认，下单页不知道选哪个。
 * 这件事放在事务里做，中途失败不会留下「两个默认」的脏状态。
 */
@Service
@RequiredArgsConstructor
public class AddressService {

    private static final Pattern PHONE = Pattern.compile("^1[3-9]\\d{9}$");

    private final UserAddressMapper addressMapper;

    public List<UserAddress> list() {
        LoginUser me = UserContext.required();
        return addressMapper.selectList(Wrappers.<UserAddress>lambdaQuery()
                .eq(UserAddress::getUserId, me.getId())
                .orderByDesc(UserAddress::getIsDefault)
                .orderByDesc(UserAddress::getId));
    }

    @Transactional
    public UserAddress save(AddressSaveRequest req) {
        LoginUser me = UserContext.required();
        if (req.getContact() == null || req.getContact().isBlank()) {
            throw new BizException("请填写联系人");
        }
        if (req.getPhone() == null || !PHONE.matcher(req.getPhone().trim()).matches()) {
            throw new BizException("手机号格式不正确");
        }
        if (req.getCity() == null || req.getCity().isBlank()
                || req.getDetail() == null || req.getDetail().isBlank()) {
            throw new BizException("请填写城市与详细地址");
        }

        UserAddress a = new UserAddress();
        a.setContact(req.getContact().trim());
        a.setPhone(req.getPhone().trim());
        a.setCity(req.getCity().trim());
        a.setDetail(req.getDetail().trim());
        a.setIsDefault(Boolean.TRUE.equals(req.getIsDefault()));

        if (req.getId() == null) {
            a.setUserId(me.getId());
            addressMapper.insert(a);
        } else {
            UserAddress old = addressMapper.selectById(req.getId());
            if (old == null) {
                throw new BizException(404, "地址不存在");
            }
            if (!me.getId().equals(old.getUserId())) {
                throw new BizException(403, "无权修改他人地址");
            }
            a.setId(req.getId());
            a.setUserId(me.getId());
            addressMapper.updateById(a);
        }

        // 第一个地址自动成为默认：用户只填一条时不会再回去点一次「设为默认」
        if (Boolean.TRUE.equals(a.getIsDefault()) || countMine(me.getId()) == 1) {
            setDefault(a.getId(), me.getId());
        }
        return addressMapper.selectById(a.getId());
    }

    @Transactional
    public void delete(Long id) {
        LoginUser me = UserContext.required();
        UserAddress a = addressMapper.selectById(id);
        if (a == null) {
            throw new BizException(404, "地址不存在");
        }
        if (!me.getId().equals(a.getUserId())) {
            throw new BizException(403, "无权删除他人地址");
        }
        addressMapper.deleteById(id);
        // 删掉的是默认地址，把剩下最新的一条顶上，避免默认地址空缺
        if (Boolean.TRUE.equals(a.getIsDefault())) {
            List<UserAddress> rest = list();
            if (!rest.isEmpty()) {
                setDefault(rest.get(0).getId(), me.getId());
            }
        }
    }

    @Transactional
    public void setDefault(Long id, Long userId) {
        UserAddress patch = new UserAddress();
        patch.setIsDefault(false);
        addressMapper.update(patch, Wrappers.<UserAddress>lambdaUpdate()
                .eq(UserAddress::getUserId, userId)
                .eq(UserAddress::getIsDefault, true));

        UserAddress one = new UserAddress();
        one.setId(id);
        one.setIsDefault(true);
        addressMapper.updateById(one);
    }

    public void setDefault(Long id) {
        LoginUser me = UserContext.required();
        UserAddress a = addressMapper.selectById(id);
        if (a == null) {
            throw new BizException(404, "地址不存在");
        }
        if (!me.getId().equals(a.getUserId())) {
            throw new BizException(403, "无权修改他人地址");
        }
        setDefault(id, me.getId());
    }

    private long countMine(Long userId) {
        return addressMapper.selectCount(Wrappers.<UserAddress>lambdaQuery()
                .eq(UserAddress::getUserId, userId));
    }
}
