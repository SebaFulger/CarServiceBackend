package com.carservice.offline;

import com.carservice.appointment.AppointmentResponse;
import com.carservice.jobtemplate.JobTemplateResponse;
import com.carservice.servicerecord.ServiceRecordResponse;
import com.carservice.vehicle.VehicleResponse;
import java.util.Collection;

/**
 * Everything a phone keeps for places without a signal. The collections are read while this is written.
 *
 * @param complete false if a limit left something out
 */
record OfflineCopy(
        boolean complete,
        Collection<VehicleResponse> vehicles,
        Collection<ServiceRecordResponse> serviceRecords,
        Collection<JobTemplateResponse> jobTemplates,
        Collection<AppointmentResponse> appointments) {}
