package com.diagnostic.agent.k8s;

import com.diagnostic.agent.analysis.HeapDiagnosticResult;
import com.diagnostic.agent.analysis.RetainedSetResult;
import com.diagnostic.agent.config.AgentConfig;
import com.diagnostic.agent.leak.LeakPrediction;
import io.fabric8.kubernetes.api.model.ObjectMeta;
import io.fabric8.kubernetes.client.DefaultKubernetesClient;
import io.fabric8.kubernetes.client.KubernetesClientException;
import io.fabric8.kubernetes.client.dsl.NonNamespaceOperation;
import io.fabric8.kubernetes.client.dsl.Resource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

public class KubernetesClient {
    private static final Logger logger = LoggerFactory.getLogger(KubernetesClient.class);

    private final AgentConfig config;
    private io.fabric8.kubernetes.client.KubernetesClient client;
    private final AtomicBoolean connected = new AtomicBoolean(false);
    private NonNamespaceOperation<HeapDiagnosticResource, HeapDiagnosticResourceList, Resource<HeapDiagnosticResource>> crdClient;

    public KubernetesClient(AgentConfig config) {
        this.config = config;
    }

    public synchronized void connect() {
        if (connected.get()) {
            logger.warn("Already connected to Kubernetes");
            return;
        }

        try {
            logger.info("Connecting to Kubernetes API...");
            client = new DefaultKubernetesClient();

            String namespace = config.getKubernetesNamespace();
            if (namespace == null) {
                namespace = client.getNamespace();
            }
            logger.info("Using Kubernetes namespace: {}", namespace);

            crdClient = client.resources(HeapDiagnosticResource.class, HeapDiagnosticResourceList.class)
                    .inNamespace(namespace);

            connected.set(true);
            logger.info("Successfully connected to Kubernetes API");

        } catch (KubernetesClientException e) {
            logger.error("Failed to connect to Kubernetes API: {}", e.getMessage());
            throw new RuntimeException("Kubernetes connection failed", e);
        } catch (Exception e) {
            logger.error("Unexpected error connecting to Kubernetes", e);
        }
    }

    public synchronized void disconnect() {
        if (!connected.compareAndSet(true, false)) {
            return;
        }

        logger.info("Disconnecting from Kubernetes API...");
        if (client != null) {
            try {
                client.close();
            } catch (Exception e) {
                logger.warn("Error closing Kubernetes client", e);
            }
            client = null;
        }
        crdClient = null;
        logger.info("Disconnected from Kubernetes API");
    }

    public void updateDiagnosticCRD(HeapDiagnosticResult result) {
        if (!connected.get() || crdClient == null) {
            logger.debug("Not connected to Kubernetes, skipping CRD update");
            return;
        }

        try {
            String resourceName = buildResourceName();
            logger.debug("Updating HeapDiagnostic CRD: {}", resourceName);

            HeapDiagnosticResource resource = crdClient.withName(resourceName).get();

            if (resource == null) {
                resource = createNewResource(resourceName, result);
                crdClient.create(resource);
                logger.info("Created new HeapDiagnostic CRD: {}", resourceName);
            } else {
                updateExistingResource(resource, result);
                crdClient.withName(resourceName).patch(resource);
                logger.debug("Updated existing HeapDiagnostic CRD: {}", resourceName);
            }

        } catch (Exception e) {
            logger.error("Failed to update diagnostic CRD", e);
        }
    }

    private String buildResourceName() {
        String podName = config.getPodName();
        if (podName == null || podName.isEmpty()) {
            podName = "unknown-pod";
        }
        return "heap-diagnostic-" + sanitizeResourceName(podName);
    }

    private String sanitizeResourceName(String name) {
        return name.toLowerCase()
                .replaceAll("[^a-z0-9-]", "-")
                .replaceAll("-+", "-")
                .replaceAll("^-|-$", "")
                .substring(0, Math.min(name.length(), 63));
    }

    private HeapDiagnosticResource createNewResource(String name, HeapDiagnosticResult result) {
        HeapDiagnosticResource resource = new HeapDiagnosticResource();
        resource.setApiVersion("diagnostic.com/v1");
        resource.setKind("HeapDiagnostic");

        ObjectMeta metadata = new ObjectMeta();
        metadata.setName(name);
        metadata.setNamespace(config.getKubernetesNamespace());
        metadata.getLabels().put("app", "heap-diagnostic-agent");
        metadata.getLabels().put("pod", config.getPodName() != null ? config.getPodName() : "unknown");
        metadata.getLabels().put("component", "java-agent");
        resource.setMetadata(metadata);

        HeapDiagnosticSpec spec = new HeapDiagnosticSpec();
        spec.setPodName(config.getPodName());
        spec.setContainerName(config.getContainerName());
        spec.setNamespace(config.getPodNamespace());
        resource.setSpec(spec);

        updateResourceStatus(resource, result);
        return resource;
    }

    private void updateExistingResource(HeapDiagnosticResource resource, HeapDiagnosticResult result) {
        updateResourceStatus(resource, result);
    }

    private void updateResourceStatus(HeapDiagnosticResource resource, HeapDiagnosticResult result) {
        HeapDiagnosticStatus status = new HeapDiagnosticStatus();
        status.setLastUpdated(new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'").format(new Date()));
        status.setSuccess(result.isSuccess());
        status.setTotalHeapBytes(result.getTotalHeapMemory());
        status.setUsedHeapBytes(result.getUsedHeapMemory());
        status.setHeapUsagePercent(result.getHeapUsagePercent());
        status.setAnalysisDurationMs(result.getAnalysisDurationMs());
        status.setErrorMessage(result.getErrorMessage());

        if (result.getTopRetainedSets() != null) {
            List<RetainedSetInfo> retainedSets = new ArrayList<>();
            for (RetainedSetResult rs : result.getTopRetainedSets()) {
                RetainedSetInfo info = new RetainedSetInfo();
                info.setClassName(rs.getClassName());
                info.setInstanceCount(rs.getInstanceCount());
                info.setShallowSizeBytes(rs.getShallowSize());
                info.setRetainedSizeBytes(rs.getRetainedSize());
                info.setRetainedToShallowRatio(rs.getRetainedToShallowRatio());
                retainedSets.add(info);
            }
            status.setTopRetainedSets(retainedSets);
        }

        if (result.getLeakPredictions() != null && !result.getLeakPredictions().isEmpty()) {
            List<LeakPredictionInfo> leakInfos = new ArrayList<>();
            for (LeakPrediction lp : result.getLeakPredictions()) {
                LeakPredictionInfo info = new LeakPredictionInfo();
                info.setClassName(lp.getClassName());
                info.setSeverity(lp.getSeverity().getValue());
                info.setConfidence(lp.getConfidence().getValue());
                info.setSizeGrowthRatePercentPerMin(lp.getSizeGrowthRate());
                info.setInstanceGrowthRatePercentPerMin(lp.getInstanceGrowthRate());
                info.setCurrentInstanceCount(lp.getCurrentInstanceCount());
                info.setCurrentTotalSizeBytes(lp.getCurrentTotalSize());
                info.setEstimatedTimeToOomMinutes(lp.getEstimatedTimeToOomMinutes());
                info.setTrendR2(lp.getTrendR2());
                info.setConsecutiveGrowthCount(lp.getConsecutiveGrowthCount());
                info.setEvidence(lp.getEvidence());
                info.setGcTuningRecommendations(lp.getGcTuningRecommendations());
                leakInfos.add(info);
            }
            status.setLeakPredictions(leakInfos);
        }

        status.setGcTuningRecommendations(result.getGcTuningRecommendations());

        resource.setStatus(status);
    }

    public boolean isConnected() {
        return connected.get();
    }

    public io.fabric8.kubernetes.client.KubernetesClient getNativeClient() {
        return client;
    }
}
