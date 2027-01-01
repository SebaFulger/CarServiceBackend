package com.carservice.message;

/** @param parts how many SMS the provider bills for it */
record Sms(String number, String text, int parts) {}
