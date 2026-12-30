package com.carservice.push;

/**
 * All that a message says. A phone lies on a workbench where customers can read it, so there is no field for a name, a
 * plate or a text that somebody has written (ADR 0019).
 *
 * @param body one of our own sentences
 * @param path the page that opens with it, behind the lock of the app
 */
record PushMessage(String title, String body, String path) {}
