package com.carservice.message;

import com.carservice.vehicle.Vehicle;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

/**
 * What is due between two days, both of which count, the earliest first. One query for each kind: together they are several
 * times as fast as one query for all (ADR 0027). Vehicles without a customer, or with an archived one, are left out, since
 * there is nobody to call.
 */
interface DueRepository extends Repository<Vehicle, UUID> {

    @Query("""
            select new com.carservice.message.DueItem(
                v.id, com.carservice.appointment.NoticeKind.INSPECTION, v.inspectionExpiresOn)
            """ + OF_CUSTOMERS
            + "where v.inspectionExpiresOn between :from and :to order by v.inspectionExpiresOn, v.id")
    List<DueItem> findInspections(LocalDate from, LocalDate to, Limit limit);

    @Query("""
            select new com.carservice.message.DueItem(
                v.id, com.carservice.appointment.NoticeKind.INSURANCE, v.insuranceExpiresOn)
            """ + OF_CUSTOMERS + "where v.insuranceExpiresOn between :from and :to order by v.insuranceExpiresOn, v.id")
    List<DueItem> findInsurances(LocalDate from, LocalDate to, Limit limit);

    @Query("""
            select new com.carservice.message.DueItem(
                v.id, com.carservice.appointment.NoticeKind.ROAD_TAX, v.roadTaxExpiresOn)
            """ + OF_CUSTOMERS + "where v.roadTaxExpiresOn between :from and :to order by v.roadTaxExpiresOn, v.id")
    List<DueItem> findRoadTaxes(LocalDate from, LocalDate to, Limit limit);

    @Query("select new com.carservice.message.DueItem(v.id, r.dueOn, r.nextDueOn, r.nextDueKm, t.id, t.name) "
            + OF_CUSTOMERS + """
            join MaintenanceRule r on r.vehicleId = v.id
            join JobTemplate t on t.id = r.jobTemplateId
            where r.dueOn between :from and :to order by r.dueOn, t.name, r.id""")
    List<DueItem> findMaintenance(LocalDate from, LocalDate to, Limit limit);

    @Query("""
            select new com.carservice.message.DueVehicleRow(
                v.id, v.licensePlate, v.brand, v.model, v.mileageKm, c.id, c.name, c.phone)
            """ + OF_CUSTOMERS + "where v.id in :ids")
    List<DueVehicleRow> read(Collection<UUID> ids);

    String OF_CUSTOMERS = "from Vehicle v join Customer c on c.id = v.customerId and c.archivedAt is null ";
}
