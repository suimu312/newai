package com.zzjiang.newai.task;

import com.zzjiang.newai.auth.AuthContext;
import com.zzjiang.newai.task.TaskDtos.SyncRequest;
import com.zzjiang.newai.task.TaskDtos.TaskInput;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 工作台任务 API：全部要求 JWT，userId 只从 AuthFilter 校验后的登录态读取，前端无法越权指定。
 */
@RestController
@RequestMapping("/api/tasks")
public class TaskController {

    private final TaskService taskService;

    public TaskController(TaskService taskService) {
        this.taskService = taskService;
    }

    @GetMapping
    public List<WorkTask> list(HttpServletRequest request) {
        return taskService.list(AuthContext.requireUserId(request));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public WorkTask create(HttpServletRequest request, @RequestBody TaskInput input) {
        return taskService.create(AuthContext.requireUserId(request), input);
    }

    @PutMapping("/{id}")
    public WorkTask update(HttpServletRequest request,
                           @PathVariable String id,
                           @RequestBody TaskInput input) {
        return taskService.update(AuthContext.requireUserId(request), id, input);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(HttpServletRequest request, @PathVariable String id) {
        taskService.delete(AuthContext.requireUserId(request), id);
    }

    /**
     * 任务快照：返回任务列表 + 当前同步版本号，供前端初始化与冲突后刷新。
     */
    @GetMapping("/snapshot")
    public TaskDtos.TaskSnapshot snapshot(HttpServletRequest request) {

        return taskService.snapshot(AuthContext.requireUserId(request));
    }

    /**
     * 工作台全量同步：携带 baseVersion 做乐观锁校验，冲突返回 409，成功返回新版本号。
     */
    @PutMapping("/sync")
    public TaskDtos.SyncResponse sync(HttpServletRequest request, @RequestBody SyncRequest body) {
        return taskService.syncVersioned(AuthContext.requireUserId(request),
                body == null ? null : body.tasks(),
                body == null ? null : body.baseVersion());
    }
}
