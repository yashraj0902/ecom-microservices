package com.app.order.repository;

import com.app.order.model.OrderNotification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface OrderNotificationRepository extends JpaRepository<OrderNotification, Long> {
}
