package com.tomato.live.customer.entity;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.util.UUID;

@Entity
@Table(name = "customers")
public class CustomerEntity {
    @Id private UUID id;

    protected CustomerEntity() {}

    public CustomerEntity(UUID id) {
        this.id = id;
    }

    public UUID getId() {
        return id;
    }
}
