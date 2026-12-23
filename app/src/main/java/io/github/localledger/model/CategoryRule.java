package io.github.localledger.model;

/** 本地分类规则：用户预设或自动学习。 */
public final class CategoryRule {
    public static final String KIND_USER = "USER";
    public static final String KIND_LEARNED = "LEARNED";

    public long id;
    public String merchantNorm = "";
    public String keyword = "";
    public String category = Categories.NONE;
    public String kind = KIND_LEARNED;
    public int hitCount = 1;
    public boolean enabled = true;
    public long createdAt;
    public long updatedAt;

    public boolean isUser() {
        return KIND_USER.equals(kind);
    }

    public boolean isKeyword() {
        return keyword != null && !keyword.isEmpty();
    }

    public String targetText() {
        return isKeyword() ? keyword : merchantNorm;
    }
}
