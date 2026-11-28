{{/* Chart name, overridable with nameOverride. */}}
{{- define "keycloak-mcp.name" -}}
{{- default .Chart.Name .Values.nameOverride | trunc 63 | trimSuffix "-" }}
{{- end }}

{{/* Full resource name: fullnameOverride, or the release name with the chart name unless it already contains it. */}}
{{- define "keycloak-mcp.fullname" -}}
{{- if .Values.fullnameOverride }}
{{- .Values.fullnameOverride | trunc 63 | trimSuffix "-" }}
{{- else }}
{{- $name := default .Chart.Name .Values.nameOverride }}
{{- if contains $name .Release.Name }}
{{- .Release.Name | trunc 63 | trimSuffix "-" }}
{{- else }}
{{- printf "%s-%s" .Release.Name $name | trunc 63 | trimSuffix "-" }}
{{- end }}
{{- end }}
{{- end }}

{{/* Chart name and version for the helm.sh/chart label. */}}
{{- define "keycloak-mcp.chart" -}}
{{- printf "%s-%s" .Chart.Name .Chart.Version | replace "+" "_" | trunc 63 | trimSuffix "-" }}
{{- end }}

{{/* Labels on every resource. */}}
{{- define "keycloak-mcp.labels" -}}
helm.sh/chart: {{ include "keycloak-mcp.chart" . }}
{{ include "keycloak-mcp.selectorLabels" . }}
app.kubernetes.io/version: {{ .Chart.AppVersion | quote }}
app.kubernetes.io/managed-by: {{ .Release.Service }}
{{- end }}

{{/* Selector labels: name and instance only, since a selector cannot change after install. */}}
{{- define "keycloak-mcp.selectorLabels" -}}
app.kubernetes.io/name: {{ include "keycloak-mcp.name" . }}
app.kubernetes.io/instance: {{ .Release.Name }}
{{- end }}

{{- define "keycloak-mcp.serviceAccountName" -}}
{{- if .Values.serviceAccount.create }}
{{- default (include "keycloak-mcp.fullname" .) .Values.serviceAccount.name }}
{{- else }}
{{- default "default" .Values.serviceAccount.name }}
{{- end }}
{{- end }}

{{/* Secret holding the exchange client secret; fails unless exactly one source is set. */}}
{{- define "keycloak-mcp.secretName" -}}
{{- $secret := .Values.exchangeClientSecret }}
{{- if eq (empty $secret.existingSecret) (empty $secret.value) }}
{{- fail "set exactly one of exchangeClientSecret.existingSecret and exchangeClientSecret.value" }}
{{- end }}
{{- default (include "keycloak-mcp.fullname" .) $secret.existingSecret }}
{{- end }}

{{/* Image reference: a digest wins over the tag; the tag defaults to the native image of appVersion. */}}
{{- define "keycloak-mcp.image" -}}
{{- if .Values.image.digest }}
{{- printf "%s@%s" .Values.image.repository .Values.image.digest }}
{{- else }}
{{- printf "%s:%s" .Values.image.repository (default (printf "%s-native" .Chart.AppVersion) .Values.image.tag) }}
{{- end }}
{{- end }}
