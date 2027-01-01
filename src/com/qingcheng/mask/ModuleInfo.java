package com.qingcheng.mask;

/** One entry under /data/adb/modules. */
final class ModuleInfo {

    String dir = "";
    String id = "";
    String name = "";
    String version = "";
    int versionCode;
    String updateJson = "";
    String author = "";
    String description = "";
    boolean disabled;
    boolean removePending;
    boolean updatePending;
    boolean webroot;
    boolean zygisk;
    boolean action;
    boolean metamodule;
    boolean sepolicy;
    boolean systemProp;

    String displayName() {
        return name == null || name.length() == 0 ? id : name;
    }

    String stateText() {
        if (removePending) return "重启后删除";
        if (updatePending) return "待更新";
        return disabled ? "已禁用" : "已启用";
    }

    String badges() {
        StringBuilder sb = new StringBuilder();
        if (zygisk) sb.append("Zygisk · ");
        if (webroot) sb.append("WebUI · ");
        if (action) sb.append("Action · ");
        if (metamodule) sb.append("元模块 · ");
        if (sepolicy) sb.append("SELinux · ");
        if (systemProp) sb.append("system.prop · ");
        if (sb.length() > 2) sb.setLength(sb.length() - 3);
        return sb.toString();
    }
}
