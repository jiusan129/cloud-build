package com.pet.monitor.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.pet.monitor.common.WaybillStatus;
import com.pet.monitor.auth.LoginUser;
import com.pet.monitor.auth.UserContext;
import com.pet.monitor.common.BizException;
import com.pet.monitor.domain.dto.PetSaveRequest;
import com.pet.monitor.domain.entity.PetProfile;
import com.pet.monitor.domain.entity.Waybill;
import com.pet.monitor.mapper.PetProfileMapper;
import com.pet.monitor.mapper.WaybillMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 宠物档案。
 *
 * 删除用逻辑删除（is_deleted=1）而不是物理删：运单里有 pet_id 外键，
 * 且历史运单要能查出"当时托运的是哪只猫"，真删会让老订单查不出来。
 * 另外有进行中运单的宠物直接拒绝删除，避免客户一边运输一边把档案删掉。
 */
@Service
@RequiredArgsConstructor
public class PetService {

    private final PetProfileMapper petProfileMapper;
    private final WaybillMapper waybillMapper;

    public List<PetProfile> list() {
        LoginUser me = UserContext.required();
        Long ownerId = "OWNER".equals(me.getRole()) ? me.getId() : null;
        return petProfileMapper.selectList(Wrappers.<PetProfile>lambdaQuery()
                .eq(ownerId != null, PetProfile::getOwnerId, ownerId)
                .orderByAsc(PetProfile::getId));
    }

    public PetProfile detail(Long id) {
        PetProfile pet = petProfileMapper.selectById(id);
        if (pet == null) {
            throw new BizException(404, "宠物档案不存在");
        }
        checkOwner(pet);
        return pet;
    }

    public Long save(PetSaveRequest req) {
        LoginUser me = UserContext.required();
        if (!"OWNER".equals(me.getRole())) {
            throw new BizException(403, "只有客户端账号可以维护宠物档案");
        }
        PetProfile patch = new PetProfile();
        patch.setName(req.getName().trim());
        patch.setSpecies(req.getSpecies().trim());
        patch.setBreed(trimToNull(req.getBreed()));
        patch.setGender(trimToNull(req.getGender()));
        patch.setAgeMonth(req.getAgeMonth());
        patch.setWeight(req.getWeight());
        patch.setVaccinated(Boolean.TRUE.equals(req.getVaccinated()));
        patch.setColor(trimToNull(req.getColor()));
        patch.setHabit(trimToNull(req.getHabit()));
        patch.setAvatar(trimToNull(req.getAvatar()));

        if (req.getId() == null) {
            patch.setOwnerId(me.getId());
            petProfileMapper.insert(patch);
        } else {
            PetProfile exist = petProfileMapper.selectById(req.getId());
            if (exist == null) {
                throw new BizException(404, "宠物档案不存在");
            }
            checkOwner(exist);
            patch.setId(exist.getId());
            petProfileMapper.updateById(patch);
        }
        return patch.getId();
    }

    public void delete(Long id) {
        PetProfile pet = petProfileMapper.selectById(id);
        if (pet == null) {
            throw new BizException(404, "宠物档案不存在");
        }
        checkOwner(pet);
        long running = waybillMapper.selectCount(Wrappers.<Waybill>lambdaQuery()
                .eq(Waybill::getPetId, id)
                .in(Waybill::getStatus, WaybillStatus.PENDING_PICKUP, WaybillStatus.IN_TRANSIT, WaybillStatus.ARRIVED));
        if (running > 0) {
            throw new BizException("该宠物有进行中的运单，无法删除");
        }
        // @TableLogic 会把 deleteById 改写成 UPDATE ... SET is_deleted = 1
        petProfileMapper.deleteById(id);
    }

    private void checkOwner(PetProfile pet) {
        LoginUser me = UserContext.required();
        if ("OWNER".equals(me.getRole()) && !me.getId().equals(pet.getOwnerId())) {
            throw new BizException(403, "无权操作该宠物档案");
        }
    }

    private String trimToNull(String s) {
        if (s == null) {
            return null;
        }
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }
}
