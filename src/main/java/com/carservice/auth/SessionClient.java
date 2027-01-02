package com.carservice.auth;

/** How a session keeps its refresh token: in a cookie or in the phone's key store. Neither accepts the other's. */
enum SessionClient {
    WEB,
    MOBILE
}
