package com.xct.gitmanager;

import org.json.JSONObject;

final class Repo {
    String name = "", fullName = "", branch = "main", description = "", language = "", updated = "", htmlUrl = "", cloneUrl = "";
    boolean isPrivate, canPush = true;
    int stars;

    static Repo from(JSONObject o) {
        Repo r = new Repo();
        r.name = o.optString("name");
        r.fullName = o.optString("full_name");
        r.branch = o.optString("default_branch", "main");
        r.description = o.isNull("description") ? "" : o.optString("description", "");
        r.language = o.isNull("language") ? "" : o.optString("language", "");
        String u = o.optString("pushed_at", o.optString("updated_at", ""));
        r.updated = u.length() >= 10 ? u.substring(0, 10) : u;
        r.htmlUrl = o.optString("html_url");
        r.cloneUrl = o.optString("clone_url");
        r.isPrivate = o.optBoolean("private");
        r.stars = o.optInt("stargazers_count");
        JSONObject p = o.optJSONObject("permissions");
        r.canPush = p == null || p.optBoolean("push") || p.optBoolean("admin");
        return r;
    }
}
