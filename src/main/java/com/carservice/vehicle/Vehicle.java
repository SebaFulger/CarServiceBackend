package com.carservice.vehicle;

import com.carservice.tenancy.BusinessEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.util.UUID;
import org.hibernate.annotations.SoftDelete;
import org.hibernate.annotations.SoftDeleteType;
import org.jspecify.annotations.Nullable;

@Entity
@Table(name = "vehicles")
@SoftDelete(strategy = SoftDeleteType.TIMESTAMP, columnName = "deleted_at")
public class Vehicle extends BusinessEntity {

    private String licensePlate;
    private String vin;
    private String brand;
    private String model;
    private Integer year;
    private String engine;

    @Enumerated(EnumType.STRING)
    private Fuel fuel;

    private String colour;
    private Integer mileageKm;
    private String notes;
    private LocalDate inspectionExpiresOn;
    private LocalDate insuranceExpiresOn;
    private LocalDate roadTaxExpiresOn;
    private UUID customerId;

    /** Computed by the database from the columns above. Only for queries: after a change it is out of date here. */
    @Column(insertable = false, updatable = false)
    private String searchText;

    protected Vehicle() {}

    Vehicle(VehicleDetails details) {
        updateDetails(details);
    }

    final void updateDetails(VehicleDetails details) {
        this.licensePlate = details.licensePlate();
        this.vin = details.vin();
        this.brand = details.brand();
        this.model = details.model();
        this.year = details.year();
        this.engine = details.engine();
        this.fuel = details.fuel();
        this.colour = details.colour();
        this.mileageKm = details.mileageKm();
        this.notes = details.notes();
        this.inspectionExpiresOn = details.inspectionExpiresOn();
        this.insuranceExpiresOn = details.insuranceExpiresOn();
        this.roadTaxExpiresOn = details.roadTaxExpiresOn();
        this.customerId = details.customerId();
    }

    void giveTo(@Nullable UUID customerId) {
        this.customerId = customerId;
    }

    /** Whether the last known mileage would go down, which only an owner may do (ADR 0014). */
    public boolean wouldLoseKilometres(@Nullable Integer newMileageKm) {
        return mileageKm != null && (newMileageKm == null || newMileageKm < mileageKm);
    }

    /** Taken from the newest work on the vehicle. */
    public void updateMileage(int mileageKm) {
        this.mileageKm = mileageKm;
    }

    VehicleDetails details() {
        return new VehicleDetails(
                licensePlate,
                vin,
                brand,
                model,
                year,
                engine,
                fuel,
                colour,
                mileageKm,
                notes,
                inspectionExpiresOn,
                insuranceExpiresOn,
                roadTaxExpiresOn,
                customerId);
    }

    public @Nullable Integer getMileageKm() {
        return mileageKm;
    }

    public @Nullable UUID getCustomerId() {
        return customerId;
    }
}
