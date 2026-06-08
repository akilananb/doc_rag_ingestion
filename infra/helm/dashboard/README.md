# Kubernetes Dashboard Helm Chart

This Helm chart installs the Kubernetes Dashboard with admin access configured.

## Installation

To install the chart:

```bash
helm install dashboard ./infra/helm/dashboard
```

## Accessing the Dashboard

After installation, port-forward the service:

```bash
kubectl port-forward -n kubernetes-dashboard svc/kubernetes-dashboard 8443:443
```

Then access https://localhost:8443 and use token authentication.

To get the token:

```bash
kubectl create token dashboard-admin -n kubernetes-dashboard
```

## Configuration

The following table lists the configurable parameters of the Kubernetes Dashboard chart and their default values.

| Parameter | Description | Default |
|-----------|-------------|---------|
| `namespace` | Namespace to deploy the dashboard | `kubernetes-dashboard` |
| `serviceAccount.name` | Name of the admin service account | `dashboard-admin` |
| `clusterRoleBinding.name` | Name of the cluster role binding | `dashboard-admin-binding` |
| `clusterRoleBinding.clusterRole` | Cluster role to bind | `cluster-admin` |
| `image.repository` | Dashboard image repository | `kubernetesui/dashboard` |
| `image.tag` | Dashboard image tag | `v2.7.0` |
| `image.pullPolicy` | Image pull policy | `IfNotPresent` |
| `metricsScraper.image.repository` | Metrics scraper image repository | `kubernetesui/metrics-scraper` |
| `metricsScraper.image.tag` | Metrics scraper image tag | `v2.7.0` |
| `metricsScraper.image.pullPolicy` | Metrics scraper image pull policy | `IfNotPresent` |
| `service.type` | Service type | `ClusterIP` |
| `service.port` | Service port | `443` |
| `service.targetPort` | Service target port | `8443` |
| `replicas` | Number of dashboard replicas | `1` |
| `resources` | Dashboard resource limits/requests | See values.yaml |
| `metricsScraperResources` | Metrics scraper resource limits/requests | See values.yaml |