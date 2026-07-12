package com.flownode.backend.core.execution.node;

import com.flownode.backend.core.exception.NodeExecutionException;
import com.flownode.backend.core.execution.context.WorkflowExecutionContext;

public abstract class BaseNode implements Node{

    protected String nodeName;
    protected final String nodeId;
    protected final NodeType nodeType;

    public BaseNode(String nodeName, String nodeId, NodeType nodeType){
        this.nodeId = nodeId;
        this.nodeName = nodeName;
        this.nodeType = nodeType;
    }

    @Override
    public String getNodeId(){
        return this.nodeId;
    }


    @Override
    public final void execute(WorkflowExecutionContext context){
        try{

            beforeExecute(context);

            process(context);

            afterExecute(context);


        } catch (Exception e) {

            onFailure(context, e);

            // Re-throw so executor can handle workflow-level failure
            throw new NodeExecutionException(
                    "Node execution failed : " + nodeId,
                    e
            );
        }
    }



    protected abstract void process(WorkflowExecutionContext context);

    protected void beforeExecute(WorkflowExecutionContext context) {
        // Default: No-operation
    }

    protected void afterExecute(WorkflowExecutionContext context) {
        // Default: No-operation
    }

    protected void onFailure(WorkflowExecutionContext context, Exception e){
        // Default: No-operation
    }

}
