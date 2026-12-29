package com.carservice.vehicle;

import com.carservice.tenancy.BusinessEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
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
    private String customerName;
    private String customerPhone;

    /** Found by the database from the name and the phone. Only for queries. */
    @Column(insertable = false, updatable = false)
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
        this.customerName = details.customerName();
        this.customerPhone = details.customerPhone();
    }

    VehicleDetails details() {
        return new VehicleDetails(licensePlate, vin, brand, model, year, customerName, customerPhone);
    }

    public String getLicensePlate() {
        return licensePlate;
    }

    public @Nullable String getVin() {
        return vin;
    }

    public String getBrand() {
        return brand;
    }

    public String getModel() {
        return model;
    }

    public @Nullable Integer getYear() {
        return year;
    }

    public @Nullable String getCustomerName() {
        return customerName;
    }

    public @Nullable String getCustomerPhone() {
        return customerPhone;
    }
}
