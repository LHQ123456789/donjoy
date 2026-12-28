package dev.donjoy.service;

import dev.donjoy.dto.BookingViews.*;
import dev.donjoy.dto.Result;
import dev.donjoy.dto.VenueViews.Slot;
import dev.donjoy.entity.CourtSlot;
import dev.donjoy.mapper.BookingMapper;
import dev.donjoy.mapper.VenueMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;

import static org.springframework.http.HttpStatus.*;

@Service
@RequiredArgsConstructor
public class BookingService {
    private final BookingMapper db;
    private final VenueMapper venues;
    private final BookingTransactions tx;
    private final Clock venueClock;

    private LocalDateTime now() {
        return LocalDateTime.now(venueClock);
    }

    private static void validateKey(String key) {
        if (key == null || !key.matches("[A-Za-z0-9_-]{1,64}")) {
            throw new VenueException(BAD_REQUEST,"INVALID_REQUEST_ID","请求号应为 1 到 64 位字母、数字、下划线或短横线");
        }
    }

    private static List<Long> sortedIds(List<Long> ids) {
        if (ids == null || ids.isEmpty() || ids.size() > 200 ||
                ids.stream().anyMatch(id -> id == null || id <= 0) || new HashSet<>(ids).size() != ids.size()) {
            throw new VenueException(BAD_REQUEST,"INVALID_ITEMS","请传入 1 到 200 个互不重复的正整数编号");
        }
        return ids.stream().sorted().collect(Collectors.toList());
    }

    private static VenueException conflict(String code, String message) {
        return new VenueException(CONFLICT,code,message);
    }

    private static void require(boolean valid) {
        if (!valid) throw conflict("STATE_CONFLICT","订单、支付流水或占位状态不一致，请刷新后重试");
    }

    private static void sameRequest(boolean same) {
        if (!same) throw conflict("REQUEST_CONFLICT","请求号已用于其他参数");
    }

    private Order authorized(Order order, long uid) {
        if (order == null || order.getUserId() != uid) {
            throw new VenueException(NOT_FOUND,"ORDER_NOT_FOUND","订单不存在");
        }
        return order;
    }

    public Order create(long uid, Submit command) {
        validateKey(command.getRequestId());
        List<Long> ids = sortedIds(command.getSlotIds());
        return tx.write(() -> {
            // 同用户请求先串行检查幂等键，跨用户按升序锁具体时段。
            if (db.lockUser(uid) == null) throw new VenueException(UNAUTHORIZED,"NO_USER","账号已失效");
            Order previous = db.byRequest(uid,command.getRequestId());
            if (previous != null) {
                Order replay = hydrate(previous);
                sameRequest(previous.getRequestId().equals(command.getRequestId()) &&
                        replay.getItems().stream().map(Item::getSlotId).collect(Collectors.toList()).equals(ids));
                return replay;
            }
            List<CourtSlot> cells = new ArrayList<>();
            for (long id : ids) {
                CourtSlot cell = venues.lockSlot(id);
                if (cell == null) throw new VenueException(NOT_FOUND,"SLOT_NOT_FOUND","找不到时段 " + id);
                cells.add(cell);
            }
            Order order = quote(uid,command.getRequestId(),cells);
            db.insertOrder(order);
            for (CourtSlot cell : cells) {
                Item item = new Item();
                item.setSlotId(cell.getId());
                item.setPriceCents(cell.getPriceCents());
                db.insertItem(order,item);
                try {
                    db.occupy(item,order.getCreatedAt());
                } catch (DuplicateKeyException taken) {
                    throw unavailable(cell.getId());
                }
            }
            db.createPayment(order);
            return detail(uid,order.getId());
        });
    }

    private VenueException unavailable(long slotId) {
        return conflict("SLOT_UNAVAILABLE","时段 " + slotId + " 已被占用、已开场或已关闭");
    }

    private Order quote(long uid, String key, List<CourtSlot> cells) {
        Order order = new Order();
        order.setUserId(uid);
        order.setRequestId(key);
        order.setVenueId(cells.get(0).getVenueId());
        order.setPlayDate(cells.get(0).getPlayDate());
        LocalDateTime firstStart = order.getPlayDate().atTime(22,0);
        int total = 0;
        for (CourtSlot cell : cells) {
            if (!order.getVenueId().equals(cell.getVenueId()) || !order.getPlayDate().equals(cell.getPlayDate())) {
                throw new VenueException(BAD_REQUEST,"MIXED_SLOTS","同一笔订单须选择同馆同日的场地");
            }
            // 复用公开查询的上架、占位判断，只信任数据库里的单价。
            Slot visible = venues.slot(cell.getId());
            if (visible == null || !cell.isOpen() || !"AVAILABLE".equals(visible.getStatus())) {
                throw unavailable(cell.getId());
            }
            LocalDateTime start = cell.getPlayDate().atTime(cell.getStartHour(),0);
            if (start.isBefore(firstStart)) firstStart = start;
            total = Math.addExact(total,cell.getPriceCents());
        }
        LocalDateTime created = now().truncatedTo(ChronoUnit.MILLIS);
        if (!firstStart.isAfter(created) || !order.getPlayDate().isBefore(created.toLocalDate().plusDays(VenueService.DAYS))) {
            throw conflict("OUTSIDE_WINDOW","仅能预约未来 14 天窗口内还未开始的时段");
        }
        order.setCreatedAt(created);
        order.setTotalCents(total);
        LocalDateTime deadline = created.plusMinutes(5);
        order.setPayDeadline(deadline.isBefore(firstStart) ? deadline : firstStart);
        return order;
    }

    @Transactional(readOnly=true)
    public Order detail(long uid, long id) {
        return hydrate(authorized(db.owned(id,uid),uid));
    }

    @Transactional(readOnly=true)
    public Order find(long uid, String key) {
        validateKey(key);
        Order order = authorized(db.byRequest(uid,key),uid);
        sameRequest(key.equals(order.getRequestId()));
        return hydrate(order);
    }

    @Transactional(readOnly=true)
    public Result mine(long uid, int page, int size) {
        if (page < 1 || size < 1 || size > 50) {
            throw new VenueException(BAD_REQUEST,"INVALID_PAGE","页码至少为 1，每页 1 到 50 笔");
        }
        List<Order> orders = db.mine(uid,size,(page-1L)*size);
        if (!orders.isEmpty()) populate(orders);
        return Result.ok(orders,db.count(uid));
    }

    private Order hydrate(Order order) {
        populate(Collections.singletonList(order));
        return order;
    }

    private void populate(List<Order> orders) {
        List<Long> ids = orders.stream().map(Order::getId).collect(Collectors.toList());
        Map<Long,List<Item>> groups = db.items(ids).stream().collect(Collectors.groupingBy(Item::getOrderId));
        LocalDateTime time = now();
        for (Order order : orders) {
            List<Item> items = groups.get(order.getId());
            require(items != null && !items.isEmpty());
            order.setItems(items);
            int refunded = 0;
            for (Item item : items) {
                LocalDateTime start = order.getPlayDate().atTime(item.getStartHour(),0);
                item.setRefundDeadline(start.minusHours(1));
                item.setRefundable("BOOKED".equals(item.getStatus()) && !time.isAfter(item.getRefundDeadline()));
                if ("REFUNDED".equals(item.getStatus())) refunded += item.getPriceCents();
                if ("BOOKED".equals(item.getStatus()) && !time.isBefore(start.plusHours(1))) {
                    item.setStatus("COMPLETED");
                }
            }
            order.setRefundedCents(refunded);
        }
    }

    private enum Action { PAY, CANCEL, TIMEOUT }

    public Order pay(long uid, long id) {
        Order order = tx.write(() -> settle(authorized(db.lockOrder(id),uid),Action.PAY));
        // 超时关单需要提交，提交后再向付款人返回冲突。
        if ("CLOSED".equals(order.getStatus())) throw conflict("ORDER_CLOSED","订单已关闭，未扣款");
        return order;
    }

    public Order cancel(long uid, long id) {
        Order order = tx.write(() -> settle(authorized(db.lockOrder(id),uid),Action.CANCEL));
        if (!"CLOSED".equals(order.getStatus())) throw conflict("ALREADY_PAID","已支付订单请按明细申请退款");
        return order;
    }

    public void expire(long id) {
        tx.write(() -> {
            Order order = db.lockOrder(id);
            if (order != null && "PENDING".equals(order.getStatus()) && !now().isBefore(order.getPayDeadline())) {
                settle(order,Action.TIMEOUT);
            }
            return null;
        });
    }

    // 本地模拟渠道和业务表使用同一事务。对同一订单的支付、取消、关单都先锁订单。
    private Order settle(Order order, Action action) {
        long id = order.getId();
        if (!"PENDING".equals(order.getStatus())) return detail(order.getUserId(),id);
        Payment payment = db.payment(id);
        require(payment != null && payment.getAmountCents() == order.getTotalCents());
        List<Item> items = db.items(Collections.singletonList(id));
        require(!items.isEmpty());
        for (Item item : items) {
            require("HELD".equals(item.getStatus()));
            checkOwner(item);
        }
        LocalDateTime time = now().truncatedTo(ChronoUnit.MILLIS);
        if ("PAID".equals(payment.getStatus())) {
            // 已成功的支付优先于超时事件；核实时间和金额再补记。
            require(payment.getPaidAt() != null && payment.getPaidAt().isBefore(order.getPayDeadline()));
            confirm(order,items,payment.getPaidAt());
        } else if ("OPEN".equals(payment.getStatus()) && action == Action.PAY && time.isBefore(order.getPayDeadline())) {
            require(db.capture(id,time) == 1);
            confirm(order,items,time);
        } else {
            if ("OPEN".equals(payment.getStatus())) {
                require(db.closePayment(id,time) == 1);
            } else if (!"CLOSED".equals(payment.getStatus())) {
                throw conflict("PAYMENT_UNKNOWN","支付状态待确认，暂时保留场地");
            }
            require(db.close(id) == 1);
            require(db.cancel(id,time) == items.size());
            for (Item item : items) require(db.release(item) == 1);
        }
        return detail(order.getUserId(),id);
    }

    private void confirm(Order order,List<Item> items,LocalDateTime at) {
        require(db.paid(order.getId(),at) == 1);
        require(db.book(order.getId()) == items.size());
    }

    private void checkOwner(Item item) {
        require(venues.lockSlot(item.getSlotId()) != null);
        require(item.getId().equals(db.owner(item.getSlotId())));
    }

    public Refund refund(long uid,long orderId,RefundRequest request) {
        LocalDateTime received = now();
        validateKey(request.getRequestId());
        List<Long> ids = sortedIds(request.getReservationIds());
        return tx.write(() -> {
            Order order = authorized(db.lockOrder(orderId),uid);
            Refund old = db.byRefundRequest(orderId,request.getRequestId());
            if (old != null) {
                old.setReservationIds(db.refundItems(old.getId()));
                sameRequest(old.getRequestId().equals(request.getRequestId()) && ids.equals(old.getReservationIds()));
                return old;
            }
            if (!"PAID".equals(order.getStatus()) && !"PARTIAL_REFUND".equals(order.getStatus())) {
                throw conflict("NOT_REFUNDABLE","当前订单状态不允许退款");
            }
            List<Item> items = selected(orderId,ids);
            int amount = 0;
            for (Item item : items) {
                if (!"BOOKED".equals(item.getStatus())) {
                    throw conflict("NOT_REFUNDABLE","预约已退订或退款处理中");
                }
                if (received.isAfter(order.getPlayDate().atTime(item.getStartHour(),0).minusHours(1))) {
                    throw conflict("REFUND_TOO_LATE","预约 " + item.getId() + " 距开场不足一小时");
                }
                checkOwner(item);
                amount += item.getPriceCents();
            }
            Refund refund = new Refund();
            refund.setRequestId(request.getRequestId());
            refund.setOrderId(orderId);
            refund.setAmountCents(amount);
            refund.setRequestedAt(received.truncatedTo(ChronoUnit.MILLIS));
            refund.setStatus("PENDING");
            refund.setReservationIds(ids);
            db.createRefund(refund);
            for (Item item : items) {
                db.addRefundItem(refund,item.getSlotId());
                require(db.requestRefund(item.getId(),refund.getRequestedAt()) == 1);
            }
            return refund;
        });
    }

    private List<Item> selected(long orderId,List<Long> ids) {
        Set<Long> wanted = new HashSet<>(ids);
        List<Item> items = db.items(Collections.singletonList(orderId)).stream()
                .filter(item -> wanted.contains(item.getId())).collect(Collectors.toList());
        if (items.size() != ids.size() || items.isEmpty()) {
            throw new VenueException(BAD_REQUEST,"WRONG_ITEMS","请选择本订单的预约明细");
        }
        return items;
    }

    @Transactional(readOnly=true)
    public Refund refundDetail(long uid,long orderId,long refundId) {
        authorized(db.owned(orderId,uid),uid);
        Refund refund = db.refund(refundId);
        if (refund == null || refund.getOrderId() != orderId) {
            throw new VenueException(NOT_FOUND,"REFUND_NOT_FOUND","退款单不存在");
        }
        refund.setReservationIds(db.refundItems(refundId));
        return refund;
    }

    public void finishRefund(long refundId) {
        Refund reference = db.refund(refundId);
        if (reference == null || !"PENDING".equals(reference.getStatus())) return;
        tx.write(() -> {
            Order order = db.lockOrder(reference.getOrderId());
            Refund refund = db.refund(refundId);
            if (!"PENDING".equals(refund.getStatus())) return null;
            require("PAID".equals(order.getStatus()) || "PARTIAL_REFUND".equals(order.getStatus()));
            Payment payment = db.payment(order.getId());
            require(payment != null && "PAID".equals(payment.getStatus()));
            require(payment.getAmountCents() == order.getTotalCents());
            List<Item> items = selected(order.getId(),db.refundItems(refundId));
            int amount = 0;
            for (Item item : items) {
                require("REFUNDING".equals(item.getStatus()));
                checkOwner(item);
                amount += item.getPriceCents();
            }
            int totalRefunded = hydrate(order).getRefundedCents() + amount;
            require(amount == refund.getAmountCents() && totalRefunded <= order.getTotalCents());
            // 模拟渠道以退款单为流水。确认成功和按原明细释放占位一起提交。
            LocalDateTime time = now().truncatedTo(ChronoUnit.MILLIS);
            require(db.completeRefund(refundId,time) == 1);
            for (Item item : items) {
                require(db.refunded(item.getId(),time) == 1);
                require(db.release(item) == 1);
            }
            String status = totalRefunded == order.getTotalCents() ? "REFUNDED" : "PARTIAL_REFUND";
            if (!status.equals(order.getStatus())) require(db.updateRefundState(order.getId(),status) == 1);
            return null;
        });
    }
}
