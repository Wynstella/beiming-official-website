package cn.beiming.follows.persistence;

/** 同键不同请求指纹：由调用方映射 409/49972。 */
public class FollowsIdempotencyConflict extends RuntimeException {
    public FollowsIdempotencyConflict(String message) {
        super(message);
    }
}
