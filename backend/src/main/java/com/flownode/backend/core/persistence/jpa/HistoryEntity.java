package com.flownode.backend.core.persistence.jpa;

import com.flownode.backend.core.state.WorkflowState;
import jakarta.persistence.*;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;
import lombok.Builder;

@Entity
@Table(name = "workflow_history")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class HistoryEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String workflowId;
    
    @Enumerated(EnumType.STRING)
    private WorkflowState finalState;
    
    @Column(length = 1000)
    private String failureReason;
    
    private long timestamp;
}
