package com.carservice.push;

/** Brings messages to the phones of one platform. Without its keys there is none, and nothing is sent. */
interface PushService {

    PushPlatform platform();

    /**
     * Once. A message that gets lost costs nothing, because the pages of the app have it all.
     *
     * @return false if there is no phone at this address any more
     */
    boolean send(String token, PushMessage message);
}
