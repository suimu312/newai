package com.zzjiang.newai.rag;

import com.zzjiang.newai.auth.AuthContext;
import com.zzjiang.newai.common.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * 个人知识库管理 API（仅正式登录用户，游客返回 403）：所有操作按当前 userId 隔离。
 */
@RestController
@RequestMapping("/api/rag")
public class RagController {

    private final RagIndexService ragIndexService;

    public RagController(RagIndexService ragIndexService) {
        this.ragIndexService = ragIndexService;
    }

    @GetMapping("/status")
    public RagIndexService.RagStatus status(HttpServletRequest request) {
        return ragIndexService.status(AuthContext.requireUserId(request));
    }

    @GetMapping("/documents")
    public List<DocumentView> documents(HttpServletRequest request) {
        long userId = AuthContext.requireUserId(request);
        return ragIndexService.listDocuments(userId).stream()
                .map(this::toView)
                .toList();
    }

    @PostMapping("/documents")
    @ResponseStatus(HttpStatus.CREATED)
    public DocumentView create(HttpServletRequest request, @RequestBody CreateDocumentRequest body) {
        long userId = AuthContext.requireUserId(request);
        if (body == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "请求体不能为空");
        }
        return toView(ragIndexService.addDocument(userId, body.title(), body.source(), body.content()));
    }

    @PostMapping(value = "/documents/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public DocumentView upload(HttpServletRequest request,
                               @RequestParam("file") MultipartFile file,
                               @RequestParam(value = "title", required = false) String title) {
        long userId = AuthContext.requireUserId(request);
        if (file == null || file.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "上传文件不能为空");
        }
        try {
            String content = new String(file.getBytes(), StandardCharsets.UTF_8);
            String docTitle = title == null || title.isBlank() ? file.getOriginalFilename() : title;
            String source = "upload:" + (file.getOriginalFilename() == null ? "file" : file.getOriginalFilename());
            return toView(ragIndexService.addDocument(userId, docTitle, source, content));
        } catch (IOException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "读取上传文件失败");
        }
    }

    @DeleteMapping("/documents/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(HttpServletRequest request, @PathVariable long id) {
        ragIndexService.deleteDocument(AuthContext.requireUserId(request), id);
    }

    @PostMapping("/reindex")
    public RagIndexService.RagStatus reindex(HttpServletRequest request) {
        long userId = AuthContext.requireUserId(request);
        ragIndexService.reindex(userId);
        return ragIndexService.status(userId);
    }

    private DocumentView toView(RagDocument doc) {
        return new DocumentView(doc.id(), doc.title(), doc.source(), doc.content().length(),
                doc.contentHash(), doc.version(), doc.createdAt().toString());
    }

    public record CreateDocumentRequest(String title, String content, String source) {
    }

    public record DocumentView(long id, String title, String source, int contentLength,
                               String contentHash, int version, String createdAt) {
    }
}
