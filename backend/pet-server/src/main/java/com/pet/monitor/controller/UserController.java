package com.pet.monitor.controller;

import com.pet.monitor.auth.vo.UserVO;
import com.pet.monitor.common.R;
import com.pet.monitor.service.ProfileService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/user")
@RequiredArgsConstructor
public class UserController {

    private final ProfileService profileService;

    /** GET /api/v1/user/profile 「我的」页资料 + 角色化统计 */
    @GetMapping("/profile")
    public R<UserVO> profile() {
        return R.ok(profileService.profile());
    }
}
