package com.reandroid.update;

/**
 * 版本信息实体，对应 version.json
 */
public class VersionInfo {
    public int versionCode;
    public String versionName;
    public String changelogEn;
    public String changelogZh;
    /** version.json 标记：这次更新更换了签名，必须卸载重装。 */
    public boolean signatureChange;
}
