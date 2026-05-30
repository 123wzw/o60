package com.diagnostic.agent.k8s;

import io.fabric8.kubernetes.api.model.Namespaced;
import io.fabric8.kubernetes.client.CustomResource;
import io.fabric8.kubernetes.model.annotation.Group;
import io.fabric8.kubernetes.model.annotation.Version;

@Group("diagnostic.com")
@Version("v1")
public class HeapDiagnosticResource extends CustomResource<HeapDiagnosticSpec, HeapDiagnosticStatus> implements Namespaced {

    @Override
    public String toString() {
        return "HeapDiagnosticResource{" +
                "metadata=" + getMetadata() +
                ", spec=" + getSpec() +
                ", status=" + getStatus() +
                '}';
    }
}
