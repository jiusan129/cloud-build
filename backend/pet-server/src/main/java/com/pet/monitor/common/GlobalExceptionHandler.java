package com.pet.monitor.common;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BindException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/** 全局异常处理：把异常统一收敛成 {code,message}，别让堆栈直接吐给小程序 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(BizException.class)
    public R<Void> handleBiz(BizException e) {
        log.warn("业务异常: code={}, msg={}", e.getCode(), e.getMessage());
        return R.fail(e.getCode(), e.getMessage());
    }

    @ExceptionHandler({MethodArgumentNotValidException.class, BindException.class})
    public R<Void> handleValid(Exception e) {
        String msg = "参数校验失败";
        if (e instanceof MethodArgumentNotValidException ex && ex.getBindingResult().getFieldError() != null) {
            msg = ex.getBindingResult().getFieldError().getDefaultMessage();
        }
        return R.fail(400, msg);
    }

    /**
     * 请求体不是合法 JSON、或字段类型对不上（如给 Long 传了 "PET001"）时抛它。
     * 这类错误本质是客户端传错，返回 400 比 500 更诚实，也免得小程序弹「服务开小差了」。
     */
    @ExceptionHandler({HttpMessageNotReadableException.class, MissingServletRequestParameterException.class})
    public R<Void> handleUnreadable(Exception e) {
        log.warn("请求参数无法解析: {}", e.getMessage());
        return R.fail(400, "请求参数格式不正确");
    }

    /**
     * 路径打错（例如把 /carrier/location 写成 /carrier/report）时 Spring 抛的是
     * NoResourceFoundException，会落到下面的兜底变成 500「服务开小差了」，
     * 排查时看不出是接口不存在。这里单独回 404，省得下次又以为是服务挂了。
     */
    @ExceptionHandler(NoResourceFoundException.class)
    public R<Void> handleNotFound(NoResourceFoundException e) {
        log.warn("接口不存在: {}", e.getResourcePath());
        return R.fail(404, "接口不存在：" + e.getResourcePath());
    }

    @ExceptionHandler(Exception.class)
    public R<Void> handleOther(Exception e) {
        // 真正的排查细节留在日志里，对外只给一句可读提示
        log.error("未处理异常", e);
        return R.fail(500, "服务开小差了，请稍后再试");
    }
}
