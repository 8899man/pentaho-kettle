package com.demo.kettle.builder;

import com.demo.kettle.model.JobSpec;
import org.pentaho.di.core.ObjectLocationSpecificationMethod;
import org.pentaho.di.job.JobHopMeta;
import org.pentaho.di.job.JobMeta;
import org.pentaho.di.job.entry.JobEntryCopy;
import org.pentaho.di.job.entries.special.JobEntrySpecial;
import org.pentaho.di.job.entries.trans.JobEntryTrans;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * 作业构建器：把 JobSpec 转成 Kettle JobMeta，最终由 getXML() 序列化为 .kjb。
 *
 * 支持的 entry：Start / Success / Dummy / Trans（运行转换）。
 * hop 条件：unconditional / true / false，分别对应无条件、成功、失败连线。
 */
public class JobMetaBuilder {

    /** 支持的作业项类型 -> 说明 */
    public static final Map<String, String> SUPPORTED_ENTRIES = new LinkedHashMap<>();
    static {
        SUPPORTED_ENTRIES.put("Start", "作业开始节点");
        SUPPORTED_ENTRIES.put("Trans", "运行一个 .ktr 转换（支持条件分支）");
        SUPPORTED_ENTRIES.put("Success", "作业成功结束节点");
        SUPPORTED_ENTRIES.put("Dummy", "空节点（用于汇合多条分支）");
    }

    public JobMeta build(JobSpec spec) throws Exception {
        if (spec == null || spec.getEntries() == null || spec.getEntries().isEmpty()) {
            throw new IllegalArgumentException("作业至少需要一个 entry");
        }

        String name = spec.getName() == null || spec.getName().trim().isEmpty()
                ? "web_generated_job" : spec.getName();
        JobMeta jobMeta = new JobMeta();
        jobMeta.setName(name);

        Map<String, JobEntryCopy> index = new LinkedHashMap<>();
        for (JobSpec.EntrySpec e : spec.getEntries()) {
            JobEntryCopy copy = buildEntry(e);
            copy.setName(e.getName());
            copy.setLocation(e.getX(), e.getY());
            copy.setDrawn(true);
            jobMeta.addJobEntry(copy);
            index.put(e.getName(), copy);
        }

        if (spec.getHops() != null) {
            for (JobSpec.HopSpec h : spec.getHops()) {
                JobEntryCopy from = index.get(h.getFrom());
                JobEntryCopy to = index.get(h.getTo());
                if (from == null || to == null) {
                    throw new IllegalArgumentException(
                            "作业 hop 引用的 entry 不存在: " + h.getFrom() + " -> " + h.getTo());
                }
                JobHopMeta hop = new JobHopMeta(from, to);
                String cond = h.getCondition() == null ? "unconditional" : h.getCondition();
                switch (cond.toLowerCase(Locale.ROOT)) {
                    case "true":
                        hop.setEvaluation(true);
                        break;
                    case "false":
                        hop.setEvaluation(false);
                        break;
                    case "unconditional":
                    default:
                        hop.setUnconditional();
                        break;
                }
                jobMeta.addJobHop(hop);
            }
        }
        return jobMeta;
    }

    private JobEntryCopy buildEntry(JobSpec.EntrySpec e) {
        Map<String, Object> cfg = e.getConfig() == null ? new LinkedHashMap<>() : e.getConfig();
        switch (e.getType()) {
            case "Start": {
                JobEntrySpecial start = new JobEntrySpecial(e.getName(), true, false);
                return new JobEntryCopy(start);
            }
            case "Success": {
                JobEntrySpecial success = new JobEntrySpecial(e.getName(), false, true);
                return new JobEntryCopy(success);
            }
            case "Dummy": {
                JobEntrySpecial dummy = new JobEntrySpecial(e.getName(), false, false);
                dummy.setDummy(true);
                return new JobEntryCopy(dummy);
            }
            case "Trans": {
                JobEntryTrans trans = new JobEntryTrans(e.getName());
                String filename = str(cfg.get("filename"));
                if (filename == null || filename.trim().isEmpty()) {
                    throw new IllegalArgumentException("Trans [" + e.getName() + "] 缺少 filename 配置");
                }
                trans.setFileName(filename);
                trans.setTransname(str(cfg.get("transname")));
                trans.setSpecificationMethod(ObjectLocationSpecificationMethod.FILENAME);
                trans.setWaitingToFinish(true);
                return new JobEntryCopy(trans);
            }
            default:
                throw new IllegalArgumentException("不支持的作业项类型: " + e.getType()
                        + "，当前支持: " + SUPPORTED_ENTRIES.keySet());
        }
    }

    private String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }
}
