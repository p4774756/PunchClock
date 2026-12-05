package com.example.plugin.gittools;

import java.util.Objects;
import java.util.Set;

/** 本機或遠端追蹤分支（#1432）。 */
public final class GitBranch {

    public final String name;
    public final String localName;
    public final boolean remote;

    private GitBranch(String name, String localName, boolean remote) {
        this.name = name;
        this.localName = localName;
        this.remote = remote;
    }

    public static GitBranch local(String name) {
        return new GitBranch(name, name, false);
    }

    /** {@code origin/feature} 的本機名稱是 {@code feature}（去掉第一段遠端名稱）。 */
    public static GitBranch remote(String name) {
        int slash = name.indexOf('/');
        String local = slash < 0 ? name : name.substring(slash + 1);
        return new GitBranch(name, local, true);
    }

    /** 給分支清單顯示的文字。 */
    public String listLabel(String current, Set<String> localNames) {
        if (remote) {
            boolean hasLocal = localNames != null && localNames.contains(localName);
            if (hasLocal && localName.equals(current)) {
                return name + "（遠端，目前已在本機 " + localName + "）";
            }
            if (hasLocal) {
                return name + "（遠端，本機已有 " + localName + "）";
            }
            return name + "（遠端，將建立本機 " + localName + "）";
        }
        return name.equals(current) ? name + "（目前）" : name;
    }

    @Override
    public String toString() {
        return name;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof GitBranch)) {
            return false;
        }
        GitBranch other = (GitBranch) o;
        return remote == other.remote && name.equals(other.name);
    }

    @Override
    public int hashCode() {
        return Objects.hash(name, remote);
    }
}
