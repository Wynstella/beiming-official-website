package cn.beiming.profile;

import cn.beiming.core.UserDataContributor;
import org.springframework.stereotype.Component;

/** 个人数据导出：成员档案。 */
@Component
class ProfileDataContributor implements UserDataContributor {

    private final ProfileStore store;

    ProfileDataContributor(ProfileStore store) {
        this.store = store;
    }

    @Override
    public String section() {
        return "profile";
    }

    @Override
    public int order() {
        return 20;
    }

    @Override
    public Object exportData(String userId) {
        return store.memberProfileOrNull(userId, "");
    }
}
