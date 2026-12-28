package dev.donjoy.mapper;

import dev.donjoy.dto.BookingViews.*;
import org.apache.ibatis.annotations.*;
import java.time.LocalDateTime;
import java.util.List;

public interface BookingMapper {
    String ORDER_VIEW = "SELECT o.*, v.name AS venue_name FROM dj_booking_order o " +
            "JOIN dj_venue v ON v.id=o.venue_id ";

    @Select("SELECT id FROM tb_user WHERE id=#{userId} FOR UPDATE")
    Long lockUser(long userId);

    @Select("SELECT * FROM dj_booking_order WHERE id=#{id} FOR UPDATE")
    Order lockOrder(long id);

    @Select(ORDER_VIEW + "WHERE o.id=#{id} AND o.user_id=#{userId}")
    Order owned(@Param("id") long id, @Param("userId") long userId);

    @Select(ORDER_VIEW + "WHERE o.user_id=#{userId} AND o.request_id=#{requestId}")
    Order byRequest(@Param("userId") long userId, @Param("requestId") String requestId);

    @Select(ORDER_VIEW + "WHERE o.user_id=#{userId} ORDER BY o.created_at DESC,o.id DESC " +
            "LIMIT #{size} OFFSET #{offset}")
    List<Order> mine(@Param("userId") long userId, @Param("size") int size, @Param("offset") long offset);

    @Select("SELECT COUNT(*) FROM dj_booking_order WHERE user_id=#{userId}")
    long count(long userId);

    @Select("<script>SELECT r.*,s.start_hour,c.court_no FROM dj_reservation r " +
            "JOIN dj_slot s ON s.id=r.slot_id JOIN dj_court c ON c.id=s.court_id " +
            "WHERE r.order_id IN " +
            "<foreach collection='ids' item='id' open='(' separator=',' close=')'>#{id}</foreach> " +
            "ORDER BY r.order_id,r.slot_id</script>")
    List<Item> items(@Param("ids") List<Long> ids);

    @Insert("INSERT INTO dj_booking_order(user_id,request_id,venue_id,play_date,total_cents,status,pay_deadline,created_at) " +
            "VALUES(#{userId},#{requestId},#{venueId},#{playDate},#{totalCents},'PENDING',#{payDeadline},#{createdAt})")
    @Options(useGeneratedKeys=true, keyProperty="id", keyColumn="id")
    int insertOrder(Order order);

    @Insert("INSERT INTO dj_reservation(order_id,slot_id,venue_id,play_date,price_cents,status,created_at) " +
            "VALUES(#{order.id},#{item.slotId},#{order.venueId},#{order.playDate},#{item.priceCents},'HELD',#{order.createdAt})")
    @Options(useGeneratedKeys=true, keyProperty="item.id", keyColumn="id")
    int insertItem(@Param("order") Order order, @Param("item") Item item);

    @Insert("INSERT INTO dj_occupancy(slot_id,reservation_id,created_at) VALUES(#{item.slotId},#{item.id},#{time})")
    int occupy(@Param("item") Item item, @Param("time") LocalDateTime time);

    @Select("SELECT reservation_id FROM dj_occupancy WHERE slot_id=#{slotId} FOR UPDATE")
    Long owner(long slotId);

    @Delete("DELETE FROM dj_occupancy WHERE slot_id=#{slotId} AND reservation_id=#{id}")
    int release(Item item);

    @Update("UPDATE dj_booking_order SET status='PAID',paid_at=#{at} WHERE id=#{id} AND status='PENDING'")
    int paid(@Param("id") long id,@Param("at") LocalDateTime at);

    @Update("UPDATE dj_booking_order SET status='CLOSED' WHERE id=#{id} AND status='PENDING'")
    int close(long id);

    @Update("UPDATE dj_reservation SET status='BOOKED' WHERE order_id=#{id} AND status='HELD'")
    int book(long id);

    @Update("UPDATE dj_reservation SET status='CANCELLED',cancelled_at=#{at} WHERE order_id=#{id} AND status='HELD'")
    int cancel(@Param("id") long id,@Param("at") LocalDateTime at);

    @Insert("INSERT INTO dj_payment(order_id,amount_cents,status,next_check_at) " +
            "VALUES(#{id},#{totalCents},'OPEN',#{payDeadline})")
    int createPayment(Order order);

    @Select("SELECT status,amount_cents,paid_at FROM dj_payment WHERE order_id=#{id} FOR UPDATE")
    Payment payment(long id);

    @Update("UPDATE dj_payment SET status='PAID',paid_at=#{at} WHERE order_id=#{id} AND status='OPEN'")
    int capture(@Param("id") long id,@Param("at") LocalDateTime at);

    @Update("UPDATE dj_payment SET status='CLOSED',closed_at=#{at} WHERE order_id=#{id} AND status='OPEN'")
    int closePayment(@Param("id") long id,@Param("at") LocalDateTime at);

    @Select("SELECT o.id FROM dj_booking_order o JOIN dj_payment p ON p.order_id=o.id " +
            "WHERE o.status='PENDING' AND o.pay_deadline<=#{now} AND p.next_check_at<=#{now} " +
            "ORDER BY p.next_check_at,o.id LIMIT 100")
    List<Long> dueOrders(LocalDateTime now);

    @Update("UPDATE dj_payment SET next_check_at=#{at} WHERE order_id=#{id}")
    int deferOrder(@Param("id") long id,@Param("at") LocalDateTime at);

    @Select("SELECT * FROM dj_refund WHERE order_id=#{orderId} AND request_id=#{requestId}")
    Refund byRefundRequest(@Param("orderId") long orderId,@Param("requestId") String requestId);

    @Select("SELECT * FROM dj_refund WHERE id=#{id}")
    Refund refund(long id);

    @Select("SELECT r.id FROM dj_refund_item i JOIN dj_reservation r " +
            "ON i.order_id=r.order_id AND i.slot_id=r.slot_id WHERE i.refund_id=#{id} ORDER BY r.id")
    List<Long> refundItems(long id);

    @Insert("INSERT INTO dj_refund(order_id,request_id,amount_cents,status,requested_at,next_check_at) " +
            "VALUES(#{orderId},#{requestId},#{amountCents},'PENDING',#{requestedAt},#{requestedAt})")
    @Options(useGeneratedKeys=true,keyProperty="id",keyColumn="id")
    int createRefund(Refund refund);

    @Insert("INSERT INTO dj_refund_item(refund_id,order_id,slot_id) VALUES(#{refund.id},#{refund.orderId},#{slotId})")
    int addRefundItem(@Param("refund") Refund refund,@Param("slotId") long slotId);

    @Update("UPDATE dj_reservation SET status='REFUNDING',refund_requested_at=#{at} " +
            "WHERE id=#{id} AND status='BOOKED'")
    int requestRefund(@Param("id") long id,@Param("at") LocalDateTime at);

    @Update("UPDATE dj_reservation SET status='REFUNDED',refunded_at=#{at} WHERE id=#{id} AND status='REFUNDING'")
    int refunded(@Param("id") long id,@Param("at") LocalDateTime at);

    @Update("UPDATE dj_refund SET status='SUCCEEDED',completed_at=#{at} WHERE id=#{id} AND status='PENDING'")
    int completeRefund(@Param("id") long id,@Param("at") LocalDateTime at);

    @Update("UPDATE dj_booking_order SET status=#{status} WHERE id=#{id} AND status IN ('PAID','PARTIAL_REFUND')")
    int updateRefundState(@Param("id") long id,@Param("status") String status);

    @Select("SELECT id FROM dj_refund WHERE status='PENDING' AND next_check_at<=#{now} " +
            "ORDER BY next_check_at,id LIMIT 100")
    List<Long> dueRefunds(LocalDateTime now);

    @Update("UPDATE dj_refund SET next_check_at=#{at} WHERE id=#{id} AND status='PENDING'")
    int deferRefund(@Param("id") long id,@Param("at") LocalDateTime at);
}
