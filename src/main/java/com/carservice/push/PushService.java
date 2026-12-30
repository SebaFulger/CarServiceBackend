package com.carservice.push;

/** Brings messages to the phones of one platform. Without its keys there is none, and nothing is sent. */
interface PushService {

    PushPlatform platform();

    /**
     * Once. A message that gets lost costs nothing, because the job is in the list.
     *
     * @return false if there is no phone at this address any more
     */
    boolean send(String token, PushMessage message);
}
