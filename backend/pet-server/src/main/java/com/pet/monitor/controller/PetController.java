package com.pet.monitor.controller;

import com.pet.monitor.common.R;
import com.pet.monitor.domain.dto.IdRequest;
import com.pet.monitor.domain.dto.PetSaveRequest;
import com.pet.monitor.domain.entity.PetProfile;
import com.pet.monitor.service.PetService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/pet")
@RequiredArgsConstructor
public class PetController {

    private final PetService petService;

    /** GET /api/v1/pet/list 客户端只回自己的；客服/管理员回全量（便于查单时核对宠物信息） */
    @GetMapping("/list")
    public R<Map<String, List<PetProfile>>> list() {
        return R.ok(Map.of("list", petService.list()));
    }

    @GetMapping("/detail")
    public R<PetProfile> detail(@RequestParam Long id) {
        return R.ok(petService.detail(id));
    }

    /** POST /api/v1/pet/save 有 id 就改，没有就新增 */
    @PostMapping("/save")
    public R<Map<String, Long>> save(@Valid @RequestBody PetSaveRequest req) {
        return R.ok(Map.of("id", petService.save(req)));
    }

    @PostMapping("/delete")
    public R<Void> delete(@Valid @RequestBody IdRequest req) {
        petService.delete(req.getId());
        return R.ok();
    }
}
