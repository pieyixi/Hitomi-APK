package app.hitomi.callBack;

import app.hitomi.client.data.userTag.UserTagList;

public interface SubscriptionCallback {
    void onSubscriptionItemClick(String name);

    String getAddTagName(UserTagList userTagList);
}
