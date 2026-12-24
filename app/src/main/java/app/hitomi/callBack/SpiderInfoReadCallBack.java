package app.hitomi.callBack;

import app.hitomi.spider.SpiderInfo;

import java.util.Map;

public interface SpiderInfoReadCallBack {

    void resultCallBack(Map<Long, SpiderInfo> resultMap);
}
