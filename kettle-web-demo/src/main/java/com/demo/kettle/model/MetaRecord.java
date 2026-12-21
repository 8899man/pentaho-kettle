package com.demo.kettle.model;

/**
 * 元数据仓库中的一条记录：一个已保存的转换定义及其元信息。
 * spec 为画布原始 JSON（TransformationSpec），ktrPath 为构建出的 .ktr 相对路径。
 */
public class MetaRecord {

    private String id;
    private String name;
    private long createdAt;
    private long updatedAt;
    private TransformationSpec spec;
    private String ktrPath;

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public long getCreatedAt() { return createdAt; }
    public void setCreatedAt(long createdAt) { this.createdAt = createdAt; }
    public long getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(long updatedAt) { this.updatedAt = updatedAt; }
    public TransformationSpec getSpec() { return spec; }
    public void setSpec(TransformationSpec spec) { this.spec = spec; }
    public String getKtrPath() { return ktrPath; }
    public void setKtrPath(String ktrPath) { this.ktrPath = ktrPath; }
}
