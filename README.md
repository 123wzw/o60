# Heap Diagnostic Agent

一个功能强大的Java Agent（插桩），可以动态附着到运行在Kubernetes Pod中的Java进程上，定期抓取堆转储（Heap Dump）、分析对象直方图、找出最大保留集（Retained Set）的类，并通过Kubernetes CRD和Prometheus暴露诊断结果。

## 功能特性

- **JVM TI 原生接口**：通过C++编写的JVM TI代理实现高性能堆分析
- **动态附着**：支持premain启动时加载和agentmain运行时动态附着
- **定期堆分析**：可配置的间隔执行堆转储和分析
- **对象直方图**：统计各类的实例数量和浅堆（Shallow Heap）大小
- **保留集分析**：估算各类的保留堆（Retained Heap）大小
- **Kubernetes集成**：通过CRD自动上报诊断结果
- **Prometheus监控**：内置Prometheus HTTP服务器暴露指标
- **优雅降级**：原生库不可用时自动回退到Java实现

## 项目结构

```
o60/
├── pom.xml                          # Maven配置文件
├── README.md                        # 项目文档
├── src/
│   └── main/
│       ├── java/com/diagnostic/agent/
│       │   ├── HeapDiagnosticAgent.java     # Agent主类
│       │   ├── analysis/                    # 堆分析模块
│       │   │   ├── HeapAnalyzer.java
│       │   │   ├── HeapDiagnosticResult.java
│       │   │   └── RetainedSetResult.java
│       │   ├── config/                      # 配置模块
│       │   │   └── AgentConfig.java
│       │   ├── jvmti/                       # JVM TI接口模块
│       │   │   ├── ClassHistogramEntry.java
│       │   │   └── HeapDumpNative.java
│       │   ├── k8s/                         # Kubernetes客户端模块
│       │   │   ├── HeapDiagnosticResource.java
│       │   │   ├── HeapDiagnosticResourceList.java
│       │   │   ├── HeapDiagnosticSpec.java
│       │   │   ├── HeapDiagnosticStatus.java
│       │   │   ├── KubernetesClient.java
│       │   │   └── RetainedSetInfo.java
│       │   ├── monitor/                     # 监控模块
│       │   │   └── PrometheusExporter.java
│       │   └── scheduler/                   # 调度模块
│       │       └── DiagnosticScheduler.java
│       └── resources/
│           └── logback.xml                  # 日志配置
├── native/
│   ├── heap_agent.cpp                       # JVM TI C++实现
│   └── Makefile                             # 原生库编译脚本
└── k8s/
    ├── crd/
    │   └── heapdiagnostics-crd.yaml         # CRD定义
    ├── rbac/
    │   └── service-account.yaml             # 服务账号和RBAC配置
    └── examples/
        └── sample-deployment.yaml           # 示例部署配置
```

## 快速开始

### 1. 构建项目

#### 编译Java代码
```bash
mvn clean package
```

#### 编译原生库（可选，推荐用于生产环境）
```bash
cd native
make JAVA_HOME=/path/to/jdk
```

### 2. 安装到Kubernetes集群

#### 安装CRD
```bash
kubectl apply -f k8s/crd/heapdiagnostics-crd.yaml
```

#### 安装RBAC权限
```bash
kubectl apply -f k8s/rbac/service-account.yaml
```

### 3. 使用Agent

#### 方式一：启动时加载（推荐）
```bash
java -javaagent:heap-diagnostic-agent-1.0.0.jar \
     -Djava.library.path=/path/to/native/libs \
     -jar your-application.jar
```

#### 方式二：运行时动态附着
```bash
# 使用jps找到目标Java进程的PID
jps

# 使用jcmd动态附着agent
jcmd <pid> JVMTI.agent_load /path/to/libheapagent.so "dumpDir=/tmp,dumpInterval=300"
```

#### 方式三：Kubernetes Deployment集成
参考 `k8s/examples/sample-deployment.yaml`，将Agent添加到您的应用镜像中。

## 配置选项

### Agent参数

| 参数 | 环境变量 | 默认值 | 说明 |
|------|---------|--------|------|
| `dumpDir` | `HEAP_AGENT_DUMP_DIR` | `/tmp/heap_dumps` | 堆转储文件目录 |
| `interval` | `HEAP_AGENT_INTERVAL` | `300` | 分析间隔（秒） |
| `liveOnly` | - | `true` | 是否只分析存活对象 |
| `k8s.enabled` | `HEAP_AGENT_K8S_ENABLED` | `false` | 是否启用Kubernetes集成 |
| `k8s.namespace` | - | Pod所在命名空间 | Kubernetes命名空间 |
| `prometheus.enabled` | `HEAP_AGENT_PROMETHEUS_ENABLED` | `true` | 是否启用Prometheus |
| `prometheus.port` | `HEAP_AGENT_PROMETHEUS_PORT` | `9400` | Prometheus监听端口 |
| `maxRetainedClasses` | - | `10` | 保留集分析的类数量 |
| `minRetainedSizeMB` | - | `10` | 保留集最小阈值（MB） |
| `retainDumps` | - | `false` | 是否保留堆转储文件 |
| `maxDumpFiles` | - | `5` | 最多保留的转储文件数 |

### Kubernetes环境变量（自动注入）

```yaml
env:
  - name: POD_NAME
    valueFrom:
      fieldRef:
        fieldPath: metadata.name
  - name: POD_NAMESPACE
    valueFrom:
      fieldRef:
        fieldPath: metadata.namespace
  - name: CONTAINER_NAME
    value: "your-container-name"
```

## Prometheus指标

| 指标名称 | 标签 | 说明 |
|---------|------|------|
| `heap_diagnostic_total_heap_bytes` | pod, namespace, container | 总堆内存（字节） |
| `heap_diagnostic_used_heap_bytes` | pod, namespace, container | 已用堆内存（字节） |
| `heap_diagnostic_heap_usage_percent` | pod, namespace, container | 堆使用率（%） |
| `heap_diagnostic_analysis_duration_ms` | pod, namespace, container | 分析耗时（毫秒） |
| `heap_diagnostic_class_retained_bytes` | pod, namespace, container, class_name | 各类保留集大小（字节） |
| `heap_diagnostic_class_instance_count` | pod, namespace, container, class_name | 各类实例数量 |
| `heap_diagnostic_analysis_success` | pod, namespace, container | 分析是否成功（1/0） |

## Kubernetes CRD

### 查看诊断结果

```bash
# 查看所有诊断资源
kubectl get heapdiagnostics

# 查看某个具体诊断的详细信息
kubectl get heapdiagnostic heap-diagnostic-my-pod -o yaml

# 快速查看状态
kubectl get hd
```

### CRD示例

```yaml
apiVersion: diagnostic.com/v1
kind: HeapDiagnostic
metadata:
  name: heap-diagnostic-my-pod
  namespace: default
spec:
  podName: my-pod
  containerName: my-container
  namespace: default
status:
  lastUpdated: "2024-01-15T10:30:00Z"
  success: true
  totalHeapBytes: 1073741824
  usedHeapBytes: 536870912
  heapUsagePercent: 50.0
  analysisDurationMs: 2345
  topRetainedSets:
    - className: "java.util.HashMap"
      instanceCount: 12345
      retainedSizeBytes: 67108864
      retainedToShallowRatio: 4.2
```

## JVM TI 原生库

### 功能

- `Agent_OnLoad` / `Agent_OnAttach`：代理加载入口
- `captureHeapDump()`：捕获堆转储到文件
- `getObjectHistogram()`：获取对象直方图
- `getTotalHeapUsage()` / `getUsedHeapMemory()`：内存使用统计

### 编译要求

- JDK 11+（包含jvmti.h头文件）
- GCC 7+ 或 Clang 6+
- POSIX兼容的操作系统（Linux/macOS）

## 架构设计

### 核心模块

1. **JVM TI接口模块**
   - 提供原生级别的堆访问能力
   - 支持对象标记和遍历
   - 高性能堆转储捕获

2. **对象图分析模块**
   - 类直方图统计
   - 保留集大小估算
   - 基于JOL的对象布局分析

3. **Kubernetes客户端模块**
   - CRD资源管理
   - 自动发现和认证
   - 状态更新和事件上报

4. **监控集成模块**
   - Prometheus HTTP服务器
   - 指标收集和暴露
   - 标准JVM指标导出

## 性能注意事项

1. **分析开销**：堆分析会暂停应用线程，建议在低峰期进行
2. **内存占用**：分析期间内存使用可能临时增加20-50%
3. **间隔设置**：生产环境建议间隔不少于5分钟
4. **文件清理**：启用`retainDumps`时注意磁盘空间管理

## 故障排除

### 常见问题

1. **原生库加载失败**
   ```
   检查JAVA_HOME和java.library.path设置
   使用ldd（Linux）或otool（macOS）检查库依赖
   ```

2. **Kubernetes连接失败**
   ```
   确认Service Account权限正确
   检查RBAC配置是否包含必要的verbs
   验证Pod是否有访问API Server的网络权限
   ```

3. **Prometheus指标不可达**
   ```
   确认端口9400是否开放
   检查Pod注解prometheus.io/scrape是否为true
   验证Service和Endpoint配置
   ```

## 开发指南

### 本地测试

```bash
# 编译
mvn compile

# 运行测试应用
java -javaagent:target/heap-diagnostic-agent-1.0.0.jar \
     -cp target/classes \
     com.your.test.Application
```

### 代码规范

- Java代码遵循Google Java Style
- C++代码遵循Google C++ Style
- 使用SLF4J进行日志记录
- 所有公共API必须包含Javadoc

## 许可证

本项目采用MIT许可证。

## 贡献

欢迎提交Issue和Pull Request！
