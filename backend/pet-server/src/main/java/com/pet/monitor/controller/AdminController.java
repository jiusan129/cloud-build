package com.pet.monitor.controller;

import com.pet.monitor.common.BizException;
import com.pet.monitor.common.R;
import com.pet.monitor.domain.dto.IdRequest;
import com.pet.monitor.domain.dto.StaffSaveRequest;
import com.pet.monitor.domain.dto.UserSaveRequest;
import com.pet.monitor.domain.dto.WaybillAssignRequest;
import com.pet.monitor.service.AdminService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/admin")
@RequiredArgsConstructor
public class AdminController {

    private final AdminService adminService;

    /** GET /api/v1/admin/dashboard 数据看板 */
    @GetMapping("/dashboard")
    public R<Map<String, Object>> dashboard() {
        return R.ok(adminService.dashboard());
    }

    /** GET /api/v1/admin/users?role=ALL&keyword= */
    @GetMapping("/users")
    public R<Map<String, Object>> users(@RequestParam(required = false) String role,
                                        @RequestParam(required = false) String keyword) {
        return R.ok(adminService.users(role, keyword));
    }

    /** POST /api/v1/admin/user/toggle 启停账号 body: {id} */
    @PostMapping("/user/toggle")
    public R<Map<String, Object>> toggleUser(@Valid @RequestBody IdRequest req) {
        return R.ok(adminService.toggleUser(req.getId()));
    }

    /** GET /api/v1/admin/staff 员工档案与绑定状态 */
    @GetMapping("/staff")
    public R<List<Map<String, Object>>> staff() {
        return R.ok(adminService.staff());
    }

    /** POST /api/v1/admin/user 新增账号（四端通用，员工账号必须给登录名） */
    @PostMapping("/user")
    public R<Map<String, Object>> createUser(@RequestBody UserSaveRequest req) {
        req.setId(null);
        return R.ok(adminService.saveUser(req));
    }

    /** PUT /api/v1/admin/user 编辑账号；password 留空表示不修改 */
    @PutMapping("/user")
    public R<Map<String, Object>> updateUser(@RequestBody UserSaveRequest req) {
        if (req.getId() == null) {
            throw new BizException("缺少账号 id");
        }
        return R.ok(adminService.saveUser(req));
    }

    /** POST /api/v1/admin/staff 录入员工：只写档案，绑定码留给员工认领用 */
    @PostMapping("/staff")
    public R<Map<String, Object>> createStaff(@RequestBody StaffSaveRequest req) {
        req.setId(null);
        return R.ok(adminService.saveStaff(req));
    }

    /** PUT /api/v1/admin/staff 编辑员工档案（姓名 / 部门 / 绑定码） */
    @PutMapping("/staff")
    public R<Map<String, Object>> updateStaff(@RequestBody StaffSaveRequest req) {
        if (req.getId() == null) {
            throw new BizException("缺少员工档案 id");
        }
        return R.ok(adminService.saveStaff(req));
    }

    /** GET /api/v1/admin/waybill/pending?scope=UNASSIGNED|ASSIGNED 待派单 / 已派单待接单 */
    @GetMapping("/waybill/pending")
    public R<List<Map<String, Object>>> pendingAssign(@RequestParam(required = false) String scope) {
        return R.ok(adminService.pendingAssign(scope));
    }

    /** GET /api/v1/admin/drivers 派单可选司机（在岗司机 + 在途/待接单数） */
    @GetMapping("/drivers")
    public R<List<Map<String, Object>>> drivers() {
        return R.ok(adminService.driverOptions());
    }

    /** POST /api/v1/admin/waybill/assign 派单 / 改派 / 收回，body: {waybillId, driverId?} */
    @PostMapping("/waybill/assign")
    public R<Map<String, Object>> assign(@Valid @RequestBody WaybillAssignRequest req) {
        return R.ok(adminService.assign(req));
    }
}
