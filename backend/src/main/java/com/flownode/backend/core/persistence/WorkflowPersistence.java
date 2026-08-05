package com.flownode.backend.core.persistence;

import com.flownode.backend.core.state.NodeState;
import com.flownode.backend.core.state.WorkflowState;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * Defines the contract for workflow state persistence and provides a default in-memory adapter.
 */
public interface WorkflowPersistence {
    void saveSnapshot(WorkflowModels.WorkflowSnapshot snapshot);
    WorkflowModels.WorkflowSnapshot loadSnapshot(String workflowId);
    List<WorkflowModels.WorkflowSnapshot> getSnapshotsByState(WorkflowState state);
    void saveNodeState(String workflowId, String nodeId, NodeState state);
    void saveHistory(WorkflowModels.WorkflowHistoryRecord record);

    class InMemoryAdapter implements WorkflowPersistence {
        private final Map<String, WorkflowModels.WorkflowSnapshot> snapshots = new ConcurrentHashMap<>();
        private final Map<String, WorkflowModels.WorkflowHistoryRecord> histories = new ConcurrentHashMap<>();

        @Override
        public void saveSnapshot(WorkflowModels.WorkflowSnapshot snapshot) {
            snapshots.put(snapshot.getWorkflowId(), snapshot);
        }

        @Override
        public WorkflowModels.WorkflowSnapshot loadSnapshot(String workflowId) {
            return snapshots.get(workflowId);
        }

        @Override
        public List<WorkflowModels.WorkflowSnapshot> getSnapshotsByState(WorkflowState state) {
            return snapshots.values().stream()
                    .filter(s -> s.getWorkflowState() == state)
                    .collect(Collectors.toList());
        }

        @Override
        public void saveNodeState(String workflowId, String nodeId, NodeState state) {
            WorkflowModels.WorkflowSnapshot snap = snapshots.get(workflowId);
            if (snap != null) {
                snap.getNodeStates().put(nodeId, state);
            }
        }

        @Override
        public void saveHistory(WorkflowModels.WorkflowHistoryRecord record) {
            histories.put(record.getWorkflowId(), record);
        }
    }
}