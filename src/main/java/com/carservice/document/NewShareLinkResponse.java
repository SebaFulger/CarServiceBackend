package com.carservice.document;

/** @param url has the token, and is never shown again */
record NewShareLinkResponse(ShareLinkResponse link, String url) {}
