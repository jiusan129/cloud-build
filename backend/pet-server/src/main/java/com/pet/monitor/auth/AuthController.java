package com.pet.monitor.auth;

import com.pet.monitor.auth.dto.BindRequest;
import com.pet.monitor.auth.dto.PasswordLoginRequest;
import com.pet.monitor.auth.dto.WxLoginRequest;
import com.pet.monitor.auth.vo.LoginVO;
import com.pet.monitor.auth.vo.UserVO;
import com.pet.monitor.common.R;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** 认证接口：路径与前端 mock 的 /auth/* 完全一致，切 ENV 只改 BASE_URL */
@RestController
@RequestMapping("/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;

    @PostMapping("/wxlogin")
    public R<LoginVO> wxlogin(@Valid @RequestBody WxLoginRequest req) {
        return R.ok(authService.loginByWechat(req.getCode(), req.getOpenid()));
    }

    @PostMapping("/login")
    public R<LoginVO> login(@Valid @RequestBody PasswordLoginRequest req) {
        return R.ok(authService.loginByPassword(req.getAccount(), req.getPassword(), req.getRole()));
    }

    /** 员工认领工号：工号 + 绑定码 */
    @PostMapping("/bind")
    public R<LoginVO> bind(@Valid @RequestBody BindRequest req) {
        return R.ok(authService.bind(req.getOpenid(), req.getWorkNo(), req.getBindCode()));
    }

    /** 演示：模拟另一个微信号，便于单个微信切换四端 */
    @PostMapping("/demo")
    public R<LoginVO> demo(@RequestBody java.util.Map<String, String> body) {
        return R.ok(authService.demoLogin(body.get("role")));
    }

    @GetMapping("/me")
    public R<UserVO> me() {
        return R.ok(authService.currentUser());
    }

    @PostMapping("/logout")
    public R<Map<String, Object>> logout() {
        // 无状态 JWT：服务端不存会话，客户端丢弃 token 即为登出
        return R.ok(Map.of("ok", true));
    }
}
