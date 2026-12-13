package app.s.node;

import com.google.android.gms.wearable.MessageEvent;
import com.google.android.gms.wearable.WearableListenerService;

public class PhoneHubService extends WearableListenerService {
    @Override public void onMessageReceived(MessageEvent e) {
        if (e.getPath().startsWith(app.s.hub.Hub.PREFIX)) PhoneNode.get(this).onWatch(e.getSourceNodeId(), e.getPath(), e.getData());
    }
}
