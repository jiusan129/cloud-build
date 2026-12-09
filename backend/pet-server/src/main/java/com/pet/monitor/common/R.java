package com.pet.monitor.common;

import lombok.Data;

/**
 * 统一响应体：{ code, message, data }。
 *
 * 为什么不直接用 HTTP 状态码表达业务错误：
 * 小程序端 wx.request 只区分 success/fail，真正好用的是响应体里的 code，
 * 所以这里把 401/403 这类语义放进 code，HTTP 状态保持 200，
 * 前端 request.js 因此可以只写一套判断逻辑。
 */
@Data
public class R<T> {

    public static final int OK = 200;

    private int code;
    private String message;
    private T data;

    private R(int code, String message, T data) {
        this.code = code;
        this.message = message;
        this.data = data;
    }

    public static <T> R<T> ok(T data) {
        return new R<>(OK, "success", data);
    }

    public static <T> R<T> ok() {
        return new R<>(OK, "success", null);
    }

    public static <T> R<T> fail(int code, String message) {
        return new R<>(code, message, null);
    }
}
