package com.zzjiang.newai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zzjiang.newai.auth.AppUser;
import com.zzjiang.newai.auth.AuthController;
import com.zzjiang.newai.auth.AuthFilter;
import com.zzjiang.newai.auth.AuthService;
import com.zzjiang.newai.auth.JwtService;
import com.zzjiang.newai.auth.PasswordHasher;
import com.zzjiang.newai.auth.UserRepository;
import com.zzjiang.newai.common.ApiExceptionHandler;
import com.zzjiang.newai.task.TaskController;
import com.zzjiang.newai.task.TaskRepository;
import com.zzjiang.newai.task.TaskService;
import com.zzjiang.newai.task.WorkTask;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 鉴权 + 任务 API 集成测试：
 * 使用真实 Controller / Service / AuthFilter + 内存仓储，不依赖 MySQL 或外网。
 */
class AuthTaskApiTest {

    private static final String SECRET = "0123456789abcdef0123456789abcdef";

    private final ObjectMapper objectMapper = new ObjectMapper();
    private MockMvc mockMvc;
    private JwtService jwtService;

    @BeforeEach
    void setUp() {
        jwtService = new JwtService(objectMapper, SECRET, 24);
        UserRepository userRepository = new InMemoryUserRepository();
        TaskRepository taskRepository = new InMemoryTaskRepository();
        AuthService authService = new AuthService(userRepository, new PasswordHasher(), jwtService);
        TaskService taskService = new TaskService(taskRepository);
        mockMvc = MockMvcBuilders.standaloneSetup(new AuthController(authService, jwtService), new TaskController(taskService))
                .setControllerAdvice(new ApiExceptionHandler())
                .addFilters(new AuthFilter(jwtService, objectMapper))
                .build();
    }

    private String register(String username) throws Exception {
        String body = objectMapper.writeValueAsString(Map.of(
                "username", username, "password", "secret123", "displayName", username + " 同学"));
        MvcResult result = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.username").value(username))
                .andReturn();
        JsonNode json = objectMapper.readTree(result.getResponse().getContentAsString());
        return json.get("token").asText();
    }

    @Test
    void registerLoginAndMe() throws Exception {
        String token = register("alice");

        mockMvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("alice"))
                .andExpect(jsonPath("$.displayName").value("alice 同学"));

        mockMvc.perform(get("/api/auth/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").exists());

        String loginBody = objectMapper.writeValueAsString(Map.of("username", "alice", "password", "secret123"));
        mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(loginBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isNotEmpty());

        String wrongBody = objectMapper.writeValueAsString(Map.of("username", "alice", "password", "wrong-password"));
        mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(wrongBody))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("用户名或密码错误"));
    }

    @Test
    void taskApisRequireAuthAndIsolateUsers() throws Exception {
        mockMvc.perform(get("/api/tasks"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("未登录或登录已过期"));

        String alice = register("alice");
        String bob = register("bob");

        String createBody = objectMapper.writeValueAsString(Map.of(
                "title", "写周报", "note", "总结本周", "tag", "工作", "priority", "high"));
        mockMvc.perform(post("/api/tasks")
                        .header("Authorization", "Bearer " + alice)
                        .contentType(MediaType.APPLICATION_JSON).content(createBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.title").value("写周报"))
                .andExpect(jsonPath("$.status").value("todo"))
                .andExpect(jsonPath("$.sortOrder").value(0));

        String syncBody = objectMapper.writeValueAsString(Map.of("tasks", List.of(
                Map.of("id", "t1", "title", "写周报", "status", "todo", "priority", "high"),
                Map.of("id", "t2", "title", "复习 RAG", "status", "done", "priority", "medium")
        )));
        mockMvc.perform(put("/api/tasks/sync")
                        .header("Authorization", "Bearer " + alice)
                        .contentType(MediaType.APPLICATION_JSON).content(syncBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tasks.length()").value(2))
                .andExpect(jsonPath("$.tasks[0].id").value("t1"))
                .andExpect(jsonPath("$.tasks[1].status").value("done"))
                .andExpect(jsonPath("$.tasks[1].completedAt").isNotEmpty())
                .andExpect(jsonPath("$.version").value(1));

        mockMvc.perform(get("/api/tasks/snapshot").header("Authorization", "Bearer " + alice))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tasks.length()").value(2))
                .andExpect(jsonPath("$.version").value(1));

        // 乐观锁冲突：旧版本 baseVersion=0 再次同步应返回 409，且不覆盖已有任务
        mockMvc.perform(put("/api/tasks/sync")
                        .header("Authorization", "Bearer " + alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "baseVersion", 0,
                                "tasks", List.of(Map.of("id", "stale", "title", "旧设备任务", "status", "todo"))))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("任务已在其他设备更新（当前版本 1），请刷新后再同步"));
        mockMvc.perform(get("/api/tasks").header("Authorization", "Bearer " + alice))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));

        mockMvc.perform(get("/api/tasks").header("Authorization", "Bearer " + bob))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));

        mockMvc.perform(put("/api/tasks/sync")
                        .header("Authorization", "Bearer " + bob)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("tasks",
                                List.of(Map.of("id", "t1", "title", "Bob 的任务", "status", "doing"))))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tasks[0].title").value("Bob 的任务"))
                .andExpect(jsonPath("$.version").value(1));

        mockMvc.perform(get("/api/tasks").header("Authorization", "Bearer " + alice))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].title").value("写周报"));

        mockMvc.perform(delete("/api/tasks/t1").header("Authorization", "Bearer " + alice))
                .andExpect(status().isNoContent());
        mockMvc.perform(delete("/api/tasks/t1").header("Authorization", "Bearer " + alice))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("任务不存在"));
    }

    @Test
    void taskValidationReturnsReadableError() throws Exception {
        String token = register("carol");
        mockMvc.perform(post("/api/tasks")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"  \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("任务标题不能为空"));

        mockMvc.perform(put("/api/tasks/sync")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tasks\":null}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("tasks 不能为空"));
    }

    private static class InMemoryUserRepository extends UserRepository {
        private final Map<String, AppUser> byUsername = new LinkedHashMap<>();
        private final AtomicLong ids = new AtomicLong(1);

        InMemoryUserRepository() {
            super(null);
        }

        @Override
        public Optional<AppUser> findByUsername(String username) {
            return Optional.ofNullable(byUsername.get(username));
        }

        @Override
        public Optional<AppUser> findById(long id) {
            return byUsername.values().stream().filter(user -> user.id() == id).findFirst();
        }

        @Override
        public AppUser insert(String username, String passwordHash, String displayName) {
            AppUser user = new AppUser(ids.getAndIncrement(), username, passwordHash, displayName);
            byUsername.put(username, user);
            return user;
        }
    }

    private static class InMemoryTaskRepository extends TaskRepository {
        private final Map<Long, Map<String, WorkTask>> store = new ConcurrentHashMap<>();
        private final Map<Long, Long> versions = new ConcurrentHashMap<>();

        InMemoryTaskRepository() {
            super(null);
        }

        @Override
        public long findVersion(long userId) {
            return versions.getOrDefault(userId, 0L);
        }

        @Override
        public long lockVersion(long userId) {
            return versions.getOrDefault(userId, 0L);
        }

        @Override
        public long updateVersion(long userId, long newVersion) {
            versions.put(userId, newVersion);
            return newVersion;
        }

        private Map<String, WorkTask> userTasks(long userId) {
            return store.computeIfAbsent(userId, key -> new LinkedHashMap<>());
        }

        @Override
        public List<WorkTask> findByUserId(long userId) {
            return userTasks(userId).values().stream()
                    .sorted(Comparator.comparingInt(WorkTask::sortOrder).thenComparing(WorkTask::createdAt))
                    .toList();
        }

        @Override
        public Optional<WorkTask> findById(long userId, String id) {
            return Optional.ofNullable(userTasks(userId).get(id));
        }

        @Override
        public int nextSortOrder(long userId) {
            return userTasks(userId).values().stream().mapToInt(WorkTask::sortOrder).max().orElse(-1) + 1;
        }

        @Override
        public void insert(WorkTask task) {
            userTasks(task.userId()).put(task.id(), task);
        }

        @Override
        public int update(WorkTask task) {
            Map<String, WorkTask> tasks = userTasks(task.userId());
            if (!tasks.containsKey(task.id())) {
                return 0;
            }
            tasks.put(task.id(), task);
            return 1;
        }

        @Override
        public int delete(long userId, String id) {
            return userTasks(userId).remove(id) == null ? 0 : 1;
        }

        @Override
        public void replaceAll(long userId, List<WorkTask> tasks) {
            Map<String, WorkTask> next = new LinkedHashMap<>();
            for (WorkTask task : tasks) {
                next.put(task.id(), task);
            }
            store.put(userId, next);
        }
    }
}
