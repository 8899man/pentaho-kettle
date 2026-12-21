package com.demo.kettle.model;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 作业定义（.kjb），与 Kettle 解耦的纯数据模型。
 * 作业由若干 entry 组成，entry 之间用 hop 连接；hop 可带条件（true/false/unconditional），
 * 用于串联多个转换 + 条件分支。
 */
public class JobSpec {

    private String name;
    private List<EntrySpec> entries = new ArrayList<>();
    private List<HopSpec> hops = new ArrayList<>();

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public List<EntrySpec> getEntries() { return entries; }
    public void setEntries(List<EntrySpec> entries) { this.entries = entries; }
    public List<HopSpec> getHops() { return hops; }
    public void setHops(List<HopSpec> hops) { this.hops = hops; }

    /** 作业项：name 唯一标识，type 映射 Kettle 作业项，config 为参数 */
    public static class EntrySpec {
        private String name;
        private String type;
        private int x;
        private int y;
        private Map<String, Object> config = new java.util.HashMap<>();

        public String getName() { return name; }
        public void setName(String name) { this.name = name; }
        public String getType() { return type; }
        public void setType(String type) { this.type = type; }
        public int getX() { return x; }
        public void setX(int x) { this.x = x; }
        public int getY() { return y; }
        public void setY(int y) { this.y = y; }
        public Map<String, Object> getConfig() { return config; }
        public void setConfig(Map<String, Object> config) { this.config = config; }
    }

    /** 作业连线：from/to 是 entry name，condition 为 unconditional/true/false */
    public static class HopSpec {
        private String from;
        private String to;
        private String condition = "unconditional";

        public String getFrom() { return from; }
        public void setFrom(String from) { this.from = from; }
        public String getTo() { return to; }
        public void setTo(String to) { this.to = to; }
        public String getCondition() { return condition; }
        public void setCondition(String condition) { this.condition = condition; }
    }
}
