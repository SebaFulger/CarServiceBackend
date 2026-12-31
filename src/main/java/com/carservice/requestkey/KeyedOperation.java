package com.carservice.requestkey;

/** What a client may ask for twice with one key. Stored by name, for as long as a key counts. */
public enum KeyedOperation {
    CREATE_CUSTOMER,
    CREATE_VEHICLE,
    CREATE_SERVICE_RECORD,
    UPDATE_SERVICE_RECORD,
    CREATE_APPOINTMENT,
    CREATE_TIME_OFF,
    UPLOAD_ATTACHMENT
}
