package cn.beiming.follows.persistence;

import java.time.Instant;

/** 一条关注关系（follows 表的一行）。 */
public class FollowRecord {
    public String followId;
    public String followerUserId;
    public String followerMemberId;
    public String followeeUserId;
    public String followeeMemberId;
    public Instant createdAt;

    public FollowRecord() {
    }

    public FollowRecord(String followId, String followerUserId, String followerMemberId,
                        String followeeUserId, String followeeMemberId, Instant createdAt) {
        this.followId = followId;
        this.followerUserId = followerUserId;
        this.followerMemberId = followerMemberId;
        this.followeeUserId = followeeUserId;
        this.followeeMemberId = followeeMemberId;
        this.createdAt = createdAt;
    }
}
