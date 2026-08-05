package com.flownode.backend.core.persistence.jpa;

import com.flownode.backend.core.state.WorkflowState;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface SnapshotRepository extends JpaRepository<SnapshotEntity, String> {
    List<SnapshotEntity> findByWorkflowState(WorkflowState workflowState);
}
