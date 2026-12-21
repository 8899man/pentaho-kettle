package com.demo.kettle.model;

import java.util.ArrayList;
import java.util.List;

/**
 * 前端画布产出的"转换定义"，与 Kettle 完全解耦的纯数据模型。
 * 前端只需按这个结构输出 JSON，后端负责翻译成 Kettle 的 TransMeta。
 */
public class TransformationSpec {

    private String name;
    private List<StepSpec> steps = new ArrayList<>();
    private List<HopSpec> hops = new ArrayList<>();
    private List<ConnectionSpec> connections = new ArrayList<>();

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public List<StepSpec> getSteps() {
        return steps;
    }

    public void setSteps(List<StepSpec> steps) {
        this.steps = steps;
    }

    public List<HopSpec> getHops() {
        return hops;
    }

    public void setHops(List<HopSpec> hops) {
        this.hops = hops;
    }

    public List<ConnectionSpec> getConnections() {
        return connections;
    }

    public void setConnections(List<ConnectionSpec> connections) {
        this.connections = connections;
    }

    /** 单个步骤：name 是画布节点唯一标识，type 映射到 Kettle step 插件 id，config 是该 step 的参数 */
    public static class StepSpec {
        private String name;
        private String type;
        private int x;
        private int y;
        private java.util.Map<String, Object> config = new java.util.HashMap<>();

        public String getName() { return name; }
        public void setName(String name) { this.name = name; }
        public String getType() { return type; }
        public void setType(String type) { this.type = type; }
        public int getX() { return x; }
        public void setX(int x) { this.x = x; }
        public int getY() { return y; }
        public void setY(int y) { this.y = y; }
        public java.util.Map<String, Object> getConfig() { return config; }
        public void setConfig(java.util.Map<String, Object> config) { this.config = config; }
    }

    /** 连线：from/to 是步骤 name，对应 Kettle 的 TransHopMeta */
    public static class HopSpec {
        private String from;
        private String to;

        public String getFrom() { return from; }
        public void setFrom(String from) { this.from = from; }
        public String getTo() { return to; }
        public void setTo(String to) { this.to = to; }
    }

    /** 数据库连接定义 */
    public static class ConnectionSpec {
        private String name;
        private String type;
        private String host;
        private String port;
        private String database;
        private String user;
        private String password;

        public String getName() { return name; }
        public void setName(String name) { this.name = name; }
        public String getType() { return type; }
        public void setType(String type) { this.type = type; }
        public String getHost() { return host; }
        public void setHost(String host) { this.host = host; }
        public String getPort() { return port; }
        public void setPort(String port) { this.port = port; }
        public String getDatabase() { return database; }
        public void setDatabase(String database) { this.database = database; }
        public String getUser() { return user; }
        public void setUser(String user) { this.user = user; }
        public String getPassword() { return password; }
        public void setPassword(String password) { this.password = password; }
    }
}
