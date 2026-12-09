package com.pet.monitor.auth;

import com.pet.monitor.common.BizException;
import com.pet.monitor.domain.entity.SysUser;
import com.pet.monitor.mapper.SysUserMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 鉴权拦截器的边界测试。
 *
 * <p>这个拦截器是所有接口的唯一入口，它错一次就是全站级别的洞：
 * 漏判 401 会让未登录用户读到数据，漏判停用会让被后台停掉的账号继续接单。
 * 所以每条用例都对应一种真实的绕过方式。
 */
@ExtendWith(MockitoExtension.class)
class AuthInterceptorTest {

    @Mock
    private JwtService jwtService;

    @Mock
    private SysUserMapper sysUserMapper;

    private AuthInterceptor interceptor;
    private MockHttpServletRequest request;
    private MockHttpServletResponse response;

    @BeforeEach
    void setUp() {
        interceptor = new AuthInterceptor(jwtService, sysUserMapper);
        request = new MockHttpServletRequest();
        response = new MockHttpServletResponse();
        UserContext.clear();
    }

    @AfterEach
    void tearDown() {
        // 拦截器用 ThreadLocal 存登录态，测试之间必须清干净，
        // 否则上一个用例的身份会漏进下一个用例，变成「随机通过」的假绿
        UserContext.clear();
    }

    private static SysUser user(String role, String status) {
        SysUser u = new SysUser();
        u.setId(7L);
        u.setRoleCode(role);
        u.setAccount("zhangsan");
        u.setNickname("张三");
        u.setStatus(status);
        return u;
    }

    @Test
    @DisplayName("没带 Authorization 头：401，且不去解析 token")
    void shouldRejectRequestWithoutHeader() {
        BizException e = assertThrows(BizException.class,
                () -> interceptor.preHandle(request, response, new Object()));
        assertEquals(401, e.getCode());
        verify(jwtService, never()).parse(org.mockito.ArgumentMatchers.anyString());
    }

    @Test
    @DisplayName("Authorization 头不是 Bearer 开头：401")
    void shouldRejectNonBearerHeader() {
        request.addHeader("Authorization", "Basic dXNlcjpwYXNz");
        BizException e = assertThrows(BizException.class,
                () -> interceptor.preHandle(request, response, new Object()));
        assertEquals(401, e.getCode());
    }

    @Test
    @DisplayName("token 过期或被篡改：JwtService 抛 401，拦截器不吞异常")
    void shouldPropagateTokenParseFailure() {
        request.addHeader("Authorization", "Bearer broken.token.value");
        when(jwtService.parse("broken.token.value"))
                .thenThrow(new BizException(401, "登录已过期，请重新授权登录"));

        BizException e = assertThrows(BizException.class,
                () -> interceptor.preHandle(request, response, new Object()));
        assertEquals(401, e.getCode());
    }

    @Test
    @DisplayName("token 有效但账号已被删除：401，不让旧 id 继续往下走")
    void shouldRejectDeletedAccount() {
        request.addHeader("Authorization", "Bearer good.token");
        when(jwtService.parse("good.token")).thenReturn(new LoginUser(7L, "DRIVER", "zhangsan", "张三"));
        when(sysUserMapper.selectById(7L)).thenReturn(null);

        BizException e = assertThrows(BizException.class,
                () -> interceptor.preHandle(request, response, new Object()));
        assertEquals(401, e.getCode());
        assertTrue(e.getMessage().contains("不存在"), "提示要说清是账号没了，不是「没登录」");
    }

    @Test
    @DisplayName("账号被后台停用：401（不是 403），前端据此清登录态回登录页")
    void shouldRejectDisabledAccountWith401() {
        request.addHeader("Authorization", "Bearer good.token");
        when(jwtService.parse("good.token")).thenReturn(new LoginUser(7L, "DRIVER", "zhangsan", "张三"));
        when(sysUserMapper.selectById(7L)).thenReturn(user("DRIVER", "DISABLED"));

        BizException e = assertThrows(BizException.class,
                () -> interceptor.preHandle(request, response, new Object()));
        // 401 与 403 的区别在注释里写明了：401 是「凭证不再有效」，403 是「已登录但没权限」。
        // 停用属于前者，回 403 会让客服点一下按钮就被弹回登录页，误以为掉线。
        assertEquals(401, e.getCode());
    }

    @Test
    @DisplayName("正常请求：放行，并把身份写进 UserContext")
    void shouldPassAndPopulateContext() {
        request.addHeader("Authorization", "Bearer good.token");
        when(jwtService.parse("good.token")).thenReturn(new LoginUser(7L, "DRIVER", "zhangsan", "张三"));
        when(sysUserMapper.selectById(7L)).thenReturn(user("DRIVER", "ACTIVE"));

        assertTrue(interceptor.preHandle(request, response, new Object()));

        LoginUser me = UserContext.required();
        assertEquals(7L, me.getId());
        assertEquals("DRIVER", me.getRole());
        assertEquals("张三", me.getNickname());
    }

    @Test
    @DisplayName("角色以库里的为准，不用 token 里的快照：后台改角色立刻生效")
    void shouldUseRoleFromDatabaseNotToken() {
        request.addHeader("Authorization", "Bearer good.token");
        // token 里还是客服（签发那一刻的快照）
        when(jwtService.parse("good.token")).thenReturn(new LoginUser(7L, "CS", "zhangsan", "张三"));
        // 但库里已经被管理员改成司机
        when(sysUserMapper.selectById(7L)).thenReturn(user("DRIVER", "ACTIVE"));

        interceptor.preHandle(request, response, new Object());

        assertEquals("DRIVER", UserContext.required().getRole(),
                "若沿用 token 快照，被降权的账号还能继续用旧权限操作 3 天");
    }

    @Test
    @DisplayName("每个请求都回查主键：停用后下一个请求就拦住，不等 token 过期")
    void shouldRequeryUserEveryRequest() {
        request.addHeader("Authorization", "Bearer good.token");
        when(jwtService.parse("good.token")).thenReturn(new LoginUser(7L, "DRIVER", "zhangsan", "张三"));
        when(sysUserMapper.selectById(7L)).thenReturn(user("DRIVER", "ACTIVE"));

        interceptor.preHandle(request, response, new Object());
        interceptor.preHandle(request, response, new Object());

        // 两次请求各查一次库 —— 这是「不引入 Redis 的代价换即时生效」的有意取舍
        verify(sysUserMapper, org.mockito.Mockito.times(2)).selectById(7L);
    }

    @Test
    @DisplayName("token 里没有 id（异常签发）：直接 401，不拿 null 去查库")
    void shouldRejectTokenWithoutId() {
        request.addHeader("Authorization", "Bearer weird.token");
        when(jwtService.parse("weird.token")).thenReturn(new LoginUser(null, "ADMIN", "x", "x"));

        BizException e = assertThrows(BizException.class,
                () -> interceptor.preHandle(request, response, new Object()));
        assertEquals(401, e.getCode());
        verify(sysUserMapper, never()).selectById(anyLong());
    }

    @Test
    @DisplayName("OPTIONS 预检直接放行，不查库也不要求 token")
    void shouldPassOptionsPreflight() {
        request.setMethod("OPTIONS");
        assertTrue(interceptor.preHandle(request, response, new Object()));
        verify(jwtService, never()).parse(org.mockito.ArgumentMatchers.anyString());
    }

    @Test
    @DisplayName("请求结束后清理 ThreadLocal，避免线程池复用时串号")
    void shouldClearContextAfterCompletion() {
        request.addHeader("Authorization", "Bearer good.token");
        when(jwtService.parse("good.token")).thenReturn(new LoginUser(7L, "DRIVER", "zhangsan", "张三"));
        when(sysUserMapper.selectById(7L)).thenReturn(user("DRIVER", "ACTIVE"));
        interceptor.preHandle(request, response, new Object());
        assertEquals(7L, UserContext.required().getId());

        interceptor.afterCompletion(request, response, new Object(), null);

        // Tomcat 线程池会复用线程，不清就会让下一个请求继承上一个用户的身份
        assertThrows(BizException.class, UserContext::required);
    }
}
