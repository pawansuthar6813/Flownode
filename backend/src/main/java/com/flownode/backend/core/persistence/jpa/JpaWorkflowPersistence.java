package com.flownode.backend.core.persistence.jpa;

import com.flownode.backend.core.persistence.WorkflowModels.WorkflowSnapshot;
import com.flownode.backend.core.persistence.WorkflowModels.WorkflowHistoryRecord;
import com.flownode.backend.core.persistence.WorkflowPersistence;
import com.flownode.backend.core.state.NodeState;
import com.flownode.backend.core.state.WorkflowState;

import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

public class JpaWorkflowPersistence implements WorkflowPersistence {

    private final SnapshotRepository snapshotRepository;
    private final HistoryRepository historyRepository;
    private final org.springframework.context.ApplicationEventPublisher eventPublisher;

    public JpaWorkflowPersistence(SnapshotRepository snapshotRepository, HistoryRepository historyRepository, org.springframework.context.ApplicationEventPublisher eventPublisher) {
        this.snapshotRepository = snapshotRepository;
        this.historyRepository = historyRepository;
        this.eventPublisher = eventPublisher;
    }

    @Override
    public void saveSnapshot(WorkflowSnapshot snapshot) {
        SnapshotEntity entity = SnapshotEntity.builder()
                .workflowId(snapshot.getWorkflowId())
                .workflowState(snapshot.getWorkflowState())
                .contextData(snapshot.getContextData())
                .nodeStates(snapshot.getNodeStates())
                .conditionResults(snapshot.getConditionResults())
                .executionOrder(snapshot.getExecutionOrder())
                .scheduledNodes(snapshot.getScheduledNodes())
                .executedNodes(snapshot.getExecutedNodes())
                .timestamp(snapshot.getTimestamp())
                .build();
        snapshotRepository.save(entity);
        if (eventPublisher != null) {
            eventPublisher.publishEvent(snapshot);
        }
    }

    @Override
    public WorkflowSnapshot loadSnapshot(String workflowId) {
        Optional<SnapshotEntity> entityOpt = snapshotRepository.findById(workflowId);
        if (entityOpt.isEmpty()) return null;

        SnapshotEntity e = entityOpt.get();
        return new WorkflowSnapshot(
                e.getWorkflowId(),
                e.getWorkflowState(),
                e.getContextData(),
                e.getNodeStates(),
                e.getConditionResults(),
                e.getExecutionOrder(),
                e.getScheduledNodes(),
                e.getExecutedNodes()
        );
    }

    @Override
    public List<WorkflowSnapshot> getSnapshotsByState(WorkflowState state) {
        return snapshotRepository.findByWorkflowState(state).stream()
                .map(e -> new WorkflowSnapshot(
                        e.getWorkflowId(),
                        e.getWorkflowState(),
                        e.getContextData(),
                        e.getNodeStates(),
                        e.getConditionResults(),
                        e.getExecutionOrder(),
                        e.getScheduledNodes(),
                        e.getExecutedNodes()
                )).collect(Collectors.toList());
    }

    @Override
    public void saveNodeState(String workflowId, String nodeId, NodeState state) {
        Optional<SnapshotEntity> entityOpt = snapshotRepository.findById(workflowId);
        if (entityOpt.isPresent()) {
            SnapshotEntity e = entityOpt.get();
            e.getNodeStates().put(nodeId, state);
            snapshotRepository.save(e);
        }
    }

    @Override
    public void saveHistory(WorkflowHistoryRecord record) {
        HistoryEntity entity = HistoryEntity.builder()
                .workflowId(record.getWorkflowId())
                .finalState(record.getFinalState())
                .failureReason(record.getFailureReason())
                .timestamp(record.getTimestamp())
                .build();
        historyRepository.save(entity);
    }
}
