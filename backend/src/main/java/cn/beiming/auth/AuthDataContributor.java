package cn.beiming.auth;

import cn.beiming.core.UserDataContributor;
import org.springframework.stereotype.Component;

/** 个人数据导出：账号基本信息。 */
@Component
class AuthDataContributor implements UserDataContributor {

    private final AuthStore store;

    AuthDataContributor(AuthStore store) {
        this.store = store;
    }

    @Override
    public String section() {
        return "account";
    }

    @Override
    public int order() {
        return 10;
    }

    @Override
    public Object exportData(String userId) {
        return store.exportAccount(userId);
    }
}
