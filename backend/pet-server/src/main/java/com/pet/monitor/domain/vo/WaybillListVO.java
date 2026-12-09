package com.pet.monitor.domain.vo;

import lombok.Data;

import java.util.List;

/**
 * 运单列表分页响应。
 * 结构与小程序 `pages/waybill/list` 读取的一致（mock 也是这么给的），
 * 切 `ENV='dev'` 时页面不用改一行代码。
 */
@Data
public class WaybillListVO {

    private List<WaybillListItemVO> list;

    private long total;

    private int page;

    private boolean hasMore;

    public static WaybillListVO of(List<WaybillListItemVO> list, long total, int page, int size) {
        WaybillListVO vo = new WaybillListVO();
        vo.setList(list);
        vo.setTotal(total);
        vo.setPage(page);
        vo.setHasMore((long) page * size < total);
        return vo;
    }
}
