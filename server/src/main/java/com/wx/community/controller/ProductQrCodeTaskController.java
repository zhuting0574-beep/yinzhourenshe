package com.wx.community.controller;

import com.wx.community.api.ApiResponse;
import com.wx.community.security.AuthUser;
import com.wx.community.service.ProductQrCodeTaskService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;

@RestController
@RequestMapping("/api/admin/products/coupon-qr")
public class ProductQrCodeTaskController {
    private final ProductQrCodeTaskService tasks;

    public ProductQrCodeTaskController(ProductQrCodeTaskService tasks) { this.tasks = tasks; }

    @PostMapping(value = "/tasks", consumes = "multipart/form-data")
    public ApiResponse<?> create(@RequestPart("files") List<MultipartFile> files,
                                 @RequestParam(required = false) Long productId,
                                 @AuthenticationPrincipal AuthUser admin) throws IOException {
        return ApiResponse.ok(tasks.createTask(files, productId, admin.id()));
    }

    @GetMapping("/tasks/{taskId}")
    public ApiResponse<?> result(@PathVariable Long taskId, @AuthenticationPrincipal AuthUser admin) {
        return ApiResponse.ok(tasks.taskResult(taskId, admin.id()));
    }
}
