package com.cloudbrain.ai.core.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("rag_knowledge_doc")
public class RagKnowledgeDocEntity {
    @TableId(type = IdType.AUTO)
    private Long docId;
    private String docName;
    private String category;
    private String minioObjectKey;
    private Integer chunkCount;
    private String indexVersion;
    private String status;
    private Long uploadedBy;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
