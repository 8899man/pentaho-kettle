package com.demo.kettle.api;

import java.util.Map;

/**
 * /api/trans/build 的返回数据。
 */
public class BuildResult {

    private String name;
    private int stepCount;
    private int hopCount;
    private String xml;
    private String savedPath;

    public BuildResult() {
    }

    public BuildResult(String name, int stepCount, int hopCount, String xml, String savedPath) {
        this.name = name;
        this.stepCount = stepCount;
        this.hopCount = hopCount;
        this.xml = xml;
        this.savedPath = savedPath;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public int getStepCount() {
        return stepCount;
    }

    public void setStepCount(int stepCount) {
        this.stepCount = stepCount;
    }

    public int getHopCount() {
        return hopCount;
    }

    public void setHopCount(int hopCount) {
        this.hopCount = hopCount;
    }

    public String getXml() {
        return xml;
    }

    public void setXml(String xml) {
        this.xml = xml;
    }

    public String getSavedPath() {
        return savedPath;
    }

    public void setSavedPath(String savedPath) {
        this.savedPath = savedPath;
    }
}
