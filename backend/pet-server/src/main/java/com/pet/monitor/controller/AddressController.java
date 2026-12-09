package com.pet.monitor.controller;

import com.pet.monitor.common.R;
import com.pet.monitor.domain.dto.AddressSaveRequest;
import com.pet.monitor.domain.dto.IdRequest;
import com.pet.monitor.domain.entity.UserAddress;
import com.pet.monitor.service.AddressService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/address")
@RequiredArgsConstructor
public class AddressController {

    private final AddressService addressService;

    /** GET /api/v1/address/list 默认地址排在最前 */
    @GetMapping("/list")
    public R<List<UserAddress>> list() {
        return R.ok(addressService.list());
    }

    /** POST /api/v1/address/save 无 id 新增，有 id 编辑 */
    @PostMapping("/save")
    public R<UserAddress> save(@Valid @RequestBody AddressSaveRequest req) {
        return R.ok(addressService.save(req));
    }

    @PostMapping("/delete")
    public R<Map<String, Object>> delete(@Valid @RequestBody IdRequest req) {
        addressService.delete(req.getId());
        return R.ok(Map.of("deleted", req.getId()));
    }

    @PostMapping("/default")
    public R<Map<String, Object>> setDefault(@Valid @RequestBody IdRequest req) {
        addressService.setDefault(req.getId());
        return R.ok(Map.of("defaultId", req.getId()));
    }
}
