package com.flownode.backend.core.persistence.jpa;

import com.flownode.backend.core.state.NodeState;
import com.flownode.backend.core.state.WorkflowState;
import jakarta.persistence.*;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;
import lombok.Builder;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.util.List;
import java.util.Map;
import java.util.Set;

@Entity
@Table(name = "workflow_snapshots")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class SnapshotEntity {
    @Id
    private String workflowId;

    @Enumerated(EnumType.STRING)
    private WorkflowState workflowState;

    @JdbcTypeCode(SqlTypes.JSON)
    private Map<String, Object> contextData;

    @JdbcTypeCode(SqlTypes.JSON)
    private Map<String, NodeState> nodeStates;

    @JdbcTypeCode(SqlTypes.JSON)
    private Map<String, Boolean> conditionResults;

    @JdbcTypeCode(SqlTypes.JSON)
    private List<String> executionOrder;

    @JdbcTypeCode(SqlTypes.JSON)
    private Set<String> scheduledNodes;

    @JdbcTypeCode(SqlTypes.JSON)
    private Set<String> executedNodes;

    private long timestamp;
}
