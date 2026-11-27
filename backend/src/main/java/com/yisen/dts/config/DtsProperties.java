package com.yisen.dts.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.List;

@ConfigurationProperties(prefix = "dts")
public class DtsProperties {

    private String dataDir = "/data/yisen/DTS/data";
    private String pipelineDir = "/data/yisen/DTS/data/pipelines";
    private String logDir = "/data/yisen/DTS/logs";
    private String secretFile = "/data/yisen/DTS/data/secret.key";
    private Runner runner = new Runner();
    private Cors cors = new Cors();
    private Flink flink = new Flink();

    public String getDataDir() { return dataDir; }
    public void setDataDir(String dataDir) { this.dataDir = dataDir; }
    public String getPipelineDir() { return pipelineDir; }
    public void setPipelineDir(String pipelineDir) { this.pipelineDir = pipelineDir; }
    public String getLogDir() { return logDir; }
    public void setLogDir(String logDir) { this.logDir = logDir; }
    public String getSecretFile() { return secretFile; }
    public void setSecretFile(String secretFile) { this.secretFile = secretFile; }
    public Runner getRunner() { return runner; }
    public void setRunner(Runner runner) { this.runner = runner; }
    public Cors getCors() { return cors; }
    public void setCors(Cors cors) { this.cors = cors; }
    public Flink getFlink() { return flink; }
    public void setFlink(Flink flink) { this.flink = flink; }

    public static class Runner {
        private String mode = "mock";
        private String command = "/data/yisen/DTS/scripts/run-pipeline.sh";
        public String getMode() { return mode; }
        public void setMode(String mode) { this.mode = mode; }
        public String getCommand() { return command; }
        public void setCommand(String command) { this.command = command; }
    }

    public static class Flink {
        private String restUrl = "http://127.0.0.1:8081";
        public String getRestUrl() { return restUrl; }
        public void setRestUrl(String restUrl) { this.restUrl = restUrl; }
    }

    public static class Cors {
        private List<String> allowedOrigins = new ArrayList<>(List.of("http://localhost:5173", "http://127.0.0.1:5173"));
        public List<String> getAllowedOrigins() { return allowedOrigins; }
        public void setAllowedOrigins(List<String> allowedOrigins) { this.allowedOrigins = allowedOrigins; }
    }
}
