package app.hitomi.callBack;

import app.hitomi.dao.DownloadInfo;

import java.util.List;

public interface DownloadSearchCallback {

    void onDownloadSearchSuccess(List<DownloadInfo> mList);

    void onDownloadListHandleSuccess(List<DownloadInfo> mList);

    void onDownloadSearchFailed(List<DownloadInfo> mList);
}
