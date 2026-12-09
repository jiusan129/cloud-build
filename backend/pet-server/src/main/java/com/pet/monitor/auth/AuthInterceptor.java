package com.pet.monitor.auth;

import com.pet.monitor.common.BizException;
import com.pet.monitor.domain.entity.SysUser;
import com.pet.monitor.mapper.SysUserMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * 校验 Authorization: Bearer <token>，把身份塞进 UserContext。
 * 白名单在 WebConfig 里排除 /auth/**，登录接口本身不需要 token。
 *
 * <p>token 是无状态的，签发后最长 3 天有效，里面带的是「签发那一刻」的角色快照。
 * 只看 token 会出现这样的洞：后台把司机点了「停用」，他手机上那张 token 照样接单、
 * 照样上报位置，要等 3 天过期才真正失效；把客服改成司机，旧 token 也还是客服的权限。
 * 所以这里每个请求回查一次主键（走主键索引，几十微秒的量级），
 * 用库里的最新状态做判定 —— 后台点完「停用」下一个请求就拦住。
 */
@Component
@RequiredArgsConstructor
public class AuthInterceptor implements HandlerInterceptor {

    private final JwtService jwtService;
    private final SysUserMapper sysUserMapper;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true;
        }
        String header = request.getHeader("Authorization");
        if (header == null || !header.startsWith("Bearer ")) {
            throw new BizException(401, "未登录，请先微信授权登录");
        }
        LoginUser fromToken = jwtService.parse(header.substring(7).trim());

        SysUser user = fromToken.getId() == null ? null : sysUserMapper.selectById(fromToken.getId());
        if (user == null) {
            // 账号被删（或演示模式重置过库）时，别拿着旧 id 继续往下走
            throw new BizException(401, "账号不存在或已被删除，请重新登录");
        }
        if ("DISABLED".equals(user.getStatus())) {
            // 这里回 401 而不是 403：它描述的是「这张凭证不再有效」，前端看到 401
            // 就清登录态回登录页；403 留给「已登录但没这个权限」，
            // 否则客服点一下签收按钮被 403 弹回登录页，会被当成掉线。
            throw new BizException(401, "账号已停用，请联系管理员");
        }
        // 用库里的角色/昵称，不用 token 里的快照，改角色也能立刻生效
        UserContext.set(new LoginUser(user.getId(), user.getRoleCode(), user.getAccount(), user.getNickname()));
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response,
                                Object handler, Exception ex) {
        UserContext.clear();
    }
}
