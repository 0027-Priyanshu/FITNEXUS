package com.fitnexus.seed;

import com.fitnexus.attendance.AttendanceRecord;
import com.fitnexus.attendance.AttendanceRecordRepository;
import com.fitnexus.attendance.AttendanceStatus;
import com.fitnexus.attendance.AttendanceType;
import com.fitnexus.attendance.BookingStatus;
import com.fitnexus.attendance.ClassBooking;
import com.fitnexus.attendance.ClassBookingRepository;
import com.fitnexus.classmanagement.ClassCategory;
import com.fitnexus.classmanagement.ClassDiscipline;
import com.fitnexus.classmanagement.ClassSchedule;
import com.fitnexus.classmanagement.ClassScheduleRepository;
import com.fitnexus.classmanagement.FitnessClass;
import com.fitnexus.classmanagement.FitnessClassRepository;
import com.fitnexus.classmanagement.ScheduleStatus;
import com.fitnexus.common.time.IndiaTimeUtils;
import com.fitnexus.location.Location;
import com.fitnexus.location.LocationRepository;
import com.fitnexus.location.LocationStatus;
import com.fitnexus.location.StudioType;
import com.fitnexus.member.Member;
import com.fitnexus.member.MemberRepository;
import com.fitnexus.member.MemberStatus;
import com.fitnexus.membership.MemberSubscription;
import com.fitnexus.membership.MemberSubscriptionRepository;
import com.fitnexus.membership.MembershipPlan;
import com.fitnexus.membership.MembershipPlanRepository;
import com.fitnexus.membership.PlanCategory;
import com.fitnexus.membership.SubscriptionStatus;
import com.fitnexus.payment.Payment;
import com.fitnexus.payment.PaymentMode;
import com.fitnexus.payment.PaymentRepository;
import com.fitnexus.payment.PaymentStatus;
import com.fitnexus.payment.ReconciliationStatus;
import com.fitnexus.payment.Refund;
import com.fitnexus.payment.RefundRepository;
import com.fitnexus.payment.RefundStatus;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Deterministic, repeatable seed-data generator for an Indian multi-location gym and yoga studio chain.
 */
@Service
public class FitnexusSeedDataGenerator implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(FitnexusSeedDataGenerator.class);

    private record LocationSeed(String code, String name, StudioType type, String city, String state, String pincode, int cap) {}
    private record PlanSeed(String code, String name, PlanCategory category, int days, String priceInr) {}
    private record ClassSeed(String suffix, String title, ClassCategory category, ClassDiscipline discipline, int mins, int cap) {}

    private static final List<LocationSeed> INDIAN_LOCATIONS = List.of(
            new LocationSeed("FNX-BLR-01", "FITNEXUS Indiranagar Flagship", StudioType.HYBRID, "Bengaluru", "Karnataka", "560038", 120),
            new LocationSeed("FNX-BLR-02", "FITNEXUS Koramangala Yoga & Strength", StudioType.HYBRID, "Bengaluru", "Karnataka", "560034", 95),
            new LocationSeed("FNX-MUM-01", "FITNEXUS Bandra West Studio", StudioType.YOGA_STUDIO, "Mumbai", "Maharashtra", "400050", 75),
            new LocationSeed("FNX-MUM-02", "FITNEXUS Lower Parel Iron Club", StudioType.GYM, "Mumbai", "Maharashtra", "400013", 140),
            new LocationSeed("FNX-PUN-01", "FITNEXUS Koregaon Park Serenity", StudioType.YOGA_STUDIO, "Pune", "Maharashtra", "411001", 80),
            new LocationSeed("FNX-PUN-02", "FITNEXUS Baner Performance Hub", StudioType.HYBRID, "Pune", "Maharashtra", "411045", 110),
            new LocationSeed("FNX-DEL-01", "FITNEXUS Hauz Khas Wellness", StudioType.YOGA_STUDIO, "New Delhi", "Delhi", "110016", 70),
            new LocationSeed("FNX-GGN-01", "FITNEXUS CyberHub Athletic", StudioType.GYM, "Gurugram", "Haryana", "122002", 135),
            new LocationSeed("FNX-HYD-01", "FITNEXUS Jubilee Hills Studio", StudioType.HYBRID, "Hyderabad", "Telangana", "500033", 105),
            new LocationSeed("FNX-CHE-01", "FITNEXUS Adyar Prana & Gym", StudioType.HYBRID, "Chennai", "Tamil Nadu", "600020", 90),
            new LocationSeed("FNX-AMD-01", "FITNEXUS Satellite Fitness Club", StudioType.GYM, "Ahmedabad", "Gujarat", "380015", 100),
            new LocationSeed("FNX-KOL-01", "FITNEXUS Salt Lake Mind & Body", StudioType.HYBRID, "Kolkata", "West Bengal", "700091", 85),
            new LocationSeed("FNX-BLR-03", "FITNEXUS Whitefield Tech Park Gym", StudioType.GYM, "Bengaluru", "Karnataka", "560066", 130),
            new LocationSeed("FNX-MUM-03", "FITNEXUS Powai Lakeview Studio", StudioType.HYBRID, "Mumbai", "Maharashtra", "400076", 95),
            new LocationSeed("FNX-NOI-01", "FITNEXUS Sector 18 Powerhouse", StudioType.GYM, "Noida", "Uttar Pradesh", "201301", 115)
    );

    private static final List<PlanSeed> PLANS = List.of(
            new PlanSeed("PLN-GYM-M1", "Gym Monthly Flex", PlanCategory.GYM, 30, "2499.00"),
            new PlanSeed("PLN-GYM-Q1", "Gym Quarterly Core", PlanCategory.GYM, 90, "6499.00"),
            new PlanSeed("PLN-GYM-A1", "Gym Annual Pro", PlanCategory.GYM, 365, "19999.00"),
            new PlanSeed("PLN-YOG-M1", "Yoga Monthly Sadhana", PlanCategory.YOGA, 30, "2999.00"),
            new PlanSeed("PLN-YOG-Q1", "Yoga Quarterly Flow", PlanCategory.YOGA, 90, "7999.00"),
            new PlanSeed("PLN-ALL-H1", "All-Access Half-Yearly", PlanCategory.ALL_ACCESS, 180, "14999.00"),
            new PlanSeed("PLN-ALL-A1", "All-Access Annual Elite", PlanCategory.ALL_ACCESS, 365, "25999.00"),
            new PlanSeed("PLN-PT-M1", "Personal Training Monthly Add-on", PlanCategory.PT_ADDON, 30, "5999.00")
    );

    private static final List<ClassSeed> CLASS_TEMPLATES = List.of(
            new ClassSeed("HYG", "Morning Hatha Yoga", ClassCategory.YOGA, ClassDiscipline.HATHA_YOGA, 60, 24),
            new ClassSeed("VYG", "Power Vinyasa Flow", ClassCategory.YOGA, ClassDiscipline.VINYASA_YOGA, 60, 22),
            new ClassSeed("PRN", "Pranayama & Breathwork", ClassCategory.YOGA, ClassDiscipline.PRANAYAMA, 45, 28),
            new ClassSeed("HIT", "Metabolic HIIT Burn", ClassCategory.GYM, ClassDiscipline.HIIT, 45, 20),
            new ClassSeed("STR", "Barbell Strength Foundations", ClassCategory.GYM, ClassDiscipline.STRENGTH, 60, 18),
            new ClassSeed("SPN", "Indoor Spin Endurance", ClassCategory.GYM, ClassDiscipline.SPIN, 45, 25)
    );

    private static final String[] FIRST_NAMES = {
            "Aarav", "Vivaan", "Aditya", "Vihaan", "Arjun", "Reyansh", "Krishna", "Ishaan", "Rohan", "Kabir",
            "Ananya", "Diya", "Saanvi", "Aadhya", "Kiara", "Myra", "Meera", "Priya", "Neha", "Kavya",
            "Siddharth", "Nikhil", "Pranav", "Karthik", "Varun", "Shruti", "Pooja", "Divya", "Tanvi", "Riya"
    };

    private static final String[] LAST_NAMES = {
            "Sharma", "Verma", "Patel", "Iyer", "Nair", "Kulkarni", "Deshmukh", "Reddy", "Rao", "Mehta",
            "Joshi", "Malhotra", "Kapoor", "Bhattacharya", "Banerjee", "Chatterjee", "Gupta", "Agarwal", "Menon", "Pillai"
    };

    private static final String[] INSTRUCTORS = {
            "Coach Vikram Deshmukh", "Acharya Anjali Iyer", "Coach Arjun Menon",
            "Guru Meenakshi Rao", "Coach Rohan Malhotra", "Coach Neha Kulkarni"
    };

    private final SeedDataProperties properties;
    private final LocationRepository locationRepository;
    private final MembershipPlanRepository planRepository;
    private final MemberRepository memberRepository;
    private final MemberSubscriptionRepository subscriptionRepository;
    private final PaymentRepository paymentRepository;
    private final RefundRepository refundRepository;
    private final FitnessClassRepository fitnessClassRepository;
    private final ClassScheduleRepository scheduleRepository;
    private final ClassBookingRepository bookingRepository;
    private final AttendanceRecordRepository attendanceRepository;

    public FitnexusSeedDataGenerator(
            SeedDataProperties properties,
            LocationRepository locationRepository,
            MembershipPlanRepository planRepository,
            MemberRepository memberRepository,
            MemberSubscriptionRepository subscriptionRepository,
            PaymentRepository paymentRepository,
            RefundRepository refundRepository,
            FitnessClassRepository fitnessClassRepository,
            ClassScheduleRepository scheduleRepository,
            ClassBookingRepository bookingRepository,
            AttendanceRecordRepository attendanceRepository) {
        this.properties = properties;
        this.locationRepository = locationRepository;
        this.planRepository = planRepository;
        this.memberRepository = memberRepository;
        this.subscriptionRepository = subscriptionRepository;
        this.paymentRepository = paymentRepository;
        this.refundRepository = refundRepository;
        this.fitnessClassRepository = fitnessClassRepository;
        this.scheduleRepository = scheduleRepository;
        this.bookingRepository = bookingRepository;
        this.attendanceRepository = attendanceRepository;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!properties.isEnabled()) {
            return;
        }
        SeedSummary summary = seedIfEmpty();
        if (summary.skippedBecauseAlreadySeeded()) {
            log.info("FITNEXUS seed skipped: database already contains location records.");
        } else {
            log.info("FITNEXUS seed completed in {} ms: {}", summary.durationMs(), summary);
        }
    }

    @Transactional(transactionManager = "transactionalTransactionManager")
    public SeedSummary seedIfEmpty() {
        long started = System.currentTimeMillis();
        if (locationRepository.count() > 0) {
            return new SeedSummary(true, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, System.currentTimeMillis() - started);
        }

        Random random = new Random(properties.getRandomSeed());
        LocalDate todayIst = LocalDate.now(IndiaTimeUtils.IST_ZONE_ID);
        LocalDate historyStart = todayIst.minusMonths(Math.max(1, properties.getMonthsOfHistory()));

        // 1. Locations
        int targetLocations = Math.min(INDIAN_LOCATIONS.size(), Math.max(1, properties.getLocationCount()));
        List<Location> locations = new ArrayList<>(targetLocations);
        for (int i = 0; i < targetLocations; i++) {
            LocationSeed ls = INDIAN_LOCATIONS.get(i);
            Location loc = new Location();
            loc.setCode(ls.code());
            loc.setName(ls.name());
            loc.setStudioType(ls.type());
            loc.setCity(ls.city());
            loc.setState(ls.state());
            loc.setPincode(ls.pincode());
            loc.setTimezone("Asia/Kolkata");
            loc.setTotalCapacity(ls.cap());
            loc.setStatus(LocationStatus.ACTIVE);
            locations.add(loc);
        }
        locations = locationRepository.saveAll(locations);

        // 2. Membership Plans
        List<MembershipPlan> plans = new ArrayList<>(PLANS.size());
        for (PlanSeed ps : PLANS) {
            MembershipPlan plan = new MembershipPlan();
            plan.setLocation(null);
            plan.setPlanCode(ps.code());
            plan.setName(ps.name());
            plan.setCategory(ps.category());
            plan.setDurationDays(ps.days());
            plan.setPriceInr(new BigDecimal(ps.priceInr()));
            plan.setGstRatePct(new BigDecimal("18.00"));
            plan.setActive(true);
            plans.add(plan);
        }
        plans = planRepository.saveAll(plans);

        // 3. Members
        int memberCount = Math.max(10, properties.getMemberCount());
        int totalDays = (int) Math.max(30, todayIst.toEpochDay() - historyStart.toEpochDay());
        List<Member> members = new ArrayList<>(memberCount);
        for (int i = 1; i <= memberCount; i++) {
            Location homeLoc = locations.get(random.nextInt(locations.size()));
            String first = FIRST_NAMES[random.nextInt(FIRST_NAMES.length)];
            String last = LAST_NAMES[random.nextInt(LAST_NAMES.length)];
            LocalDate joined = historyStart.plusDays(random.nextInt(totalDays));

            Member m = new Member();
            m.setHomeLocation(homeLoc);
            m.setMemberCode(String.format("MEM-%05d", i));
            m.setFullName(first + " " + last);
            m.setEmail(String.format("%s.%s.%05d@fitnexus.in", first.toLowerCase(), last.toLowerCase(), i));
            m.setPhone(String.format("+919%09d", 100_000_000L + i * 73L % 899_999_999L));
            m.setGender(i % 2 == 0 ? "FEMALE" : "MALE");
            m.setDateOfBirth(LocalDate.of(1982 + (i % 20), 1 + (i % 12), 1 + (i % 28)));
            m.setJoinedDate(joined);
            m.setStatus(i % 25 == 0 ? MemberStatus.INACTIVE : MemberStatus.ACTIVE);
            members.add(m);
        }
        members = memberRepository.saveAll(members);

        // 4. Subscriptions, Payments & Refunds
        List<MemberSubscription> subscriptions = new ArrayList<>();
        List<Payment> payments = new ArrayList<>();
        List<Refund> refunds = new ArrayList<>();
        int subSeq = 1;
        int paySeq = 1;
        int rfdSeq = 1;

        PaymentMode[] paymentModes = PaymentMode.values();
        for (Member member : members) {
            MembershipPlan initialPlan = plans.get(random.nextInt(plans.size()));
            LocalDate startDate = member.getJoinedDate();
            LocalDate endDate = startDate.plusDays(initialPlan.getDurationDays() - 1L);

            boolean isCancelled = random.nextInt(100) < 12;
            SubscriptionStatus status;
            Instant cancelledAt = null;
            String cancelReason = null;
            if (isCancelled) {
                status = SubscriptionStatus.CANCELLED;
                LocalDate cancelDate = startDate.plusDays(Math.min(15, Math.max(1, (int) (todayIst.toEpochDay() - startDate.toEpochDay()))));
                if (cancelDate.isAfter(todayIst)) {
                    cancelDate = todayIst;
                }
                cancelledAt = cancelDate.atTime(14, 30).atZone(IndiaTimeUtils.IST_ZONE_ID).toInstant();
                cancelReason = "Relocation / schedule conflict";
            } else if (endDate.isBefore(todayIst)) {
                status = SubscriptionStatus.EXPIRED;
            } else {
                status = SubscriptionStatus.ACTIVE;
            }

            MemberSubscription sub = buildSub(member, initialPlan, member.getHomeLocation(), subSeq++, startDate, endDate, status, false, cancelledAt, cancelReason);
            subscriptions.add(sub);

            Payment pay = buildPayment(sub, paySeq++, startDate, paymentModes[random.nextInt(paymentModes.length)], random);
            payments.add(pay);

            if (isCancelled && pay.getPaymentStatus() == PaymentStatus.CAPTURED && random.nextInt(100) < 60) {
                boolean fullRefund = random.nextInt(100) < 35;
                BigDecimal refundAmt = fullRefund
                        ? pay.getNetPaidInr()
                        : pay.getNetPaidInr().multiply(new BigDecimal("0.50")).setScale(2, RoundingMode.HALF_UP);
                pay.setPaymentStatus(fullRefund ? PaymentStatus.REFUNDED : PaymentStatus.PARTIALLY_REFUNDED);

                LocalDate rfdDate = IndiaTimeUtils.toIstDate(cancelledAt);
                Refund refund = new Refund();
                refund.setPayment(pay);
                refund.setLocation(pay.getLocation());
                refund.setRefundReference(String.format("RFD-SEED-%06d", rfdSeq++));
                refund.setRefundAmountInr(refundAmt);
                refund.setRefundStatus(RefundStatus.PROCESSED);
                refund.setReason("Prorated membership cancellation refund");
                refund.setProcessedAt(cancelledAt);
                refund.setBusinessDateIst(rfdDate);
                refunds.add(refund);
            }

            // Generate a renewal for ~40% of expired subscriptions
            if (status == SubscriptionStatus.EXPIRED && random.nextInt(100) < 40) {
                MembershipPlan renewPlan = plans.get(random.nextInt(plans.size()));
                LocalDate renewStart = endDate.plusDays(1);
                if (!renewStart.isAfter(todayIst)) {
                    LocalDate renewEnd = renewStart.plusDays(renewPlan.getDurationDays() - 1L);
                    SubscriptionStatus renewStatus = renewEnd.isBefore(todayIst)
                            ? SubscriptionStatus.EXPIRED
                            : SubscriptionStatus.ACTIVE;
                    MemberSubscription renewal = buildSub(member, renewPlan, member.getHomeLocation(), subSeq++, renewStart, renewEnd, renewStatus, true, null, null);
                    subscriptions.add(renewal);
                    payments.add(buildPayment(renewal, paySeq++, renewStart, paymentModes[random.nextInt(paymentModes.length)], random));
                }
            }
        }
        subscriptionRepository.saveAll(subscriptions);
        paymentRepository.saveAll(payments);
        refundRepository.saveAll(refunds);

        // 5. Fitness Classes & Schedules
        List<FitnessClass> classes = new ArrayList<>();
        for (Location loc : locations) {
            for (ClassSeed tpl : CLASS_TEMPLATES) {
                FitnessClass fc = new FitnessClass();
                fc.setLocation(loc);
                fc.setClassCode(loc.getCode() + "-" + tpl.suffix());
                fc.setTitle(tpl.title());
                fc.setCategory(tpl.category());
                fc.setDiscipline(tpl.discipline());
                fc.setDurationMinutes(tpl.mins());
                fc.setDefaultCapacity(Math.min(tpl.cap(), loc.getTotalCapacity()));
                fc.setActive(true);
                classes.add(fc);
            }
        }
        classes = fitnessClassRepository.saveAll(classes);

        // Create schedules across the last 90 days (keeps dataset rich yet fast for local startup)
        LocalDate scheduleStart = todayIst.minusDays(90);
        List<ClassSchedule> schedules = new ArrayList<>();
        for (LocalDate day = scheduleStart; !day.isAfter(todayIst); day = day.plusDays(1)) {
            for (Location loc : locations) {
                List<FitnessClass> locClasses = classes.stream()
                        .filter(c -> c.getLocation().getId().equals(loc.getId()))
                        .toList();
                // 2 sessions per location per day (1 morning Yoga/HIIT, 1 evening Strength/Spin/Yoga)
                FitnessClass morningClass = locClasses.get((day.getDayOfMonth() + loc.getId().intValue()) % 3);
                FitnessClass eveningClass = locClasses.get(3 + ((day.getDayOfMonth() + loc.getId().intValue()) % 3));

                schedules.add(buildSchedule(morningClass, loc, day, LocalTime.of(7, 0), INSTRUCTORS[random.nextInt(INSTRUCTORS.length)], todayIst));
                schedules.add(buildSchedule(eveningClass, loc, day, LocalTime.of(18, 30), INSTRUCTORS[random.nextInt(INSTRUCTORS.length)], todayIst));
            }
        }
        schedules = scheduleRepository.saveAll(schedules);

        // 6. Bookings & Attendance Records
        List<ClassBooking> bookings = new ArrayList<>();
        List<AttendanceRecord> attendanceRecords = new ArrayList<>();
        Set<String> floorAttendedKeys = new HashSet<>();

        for (ClassSchedule schedule : schedules) {
            Location loc = schedule.getLocation();
            List<Member> locMembers = members.stream()
                    .filter(m -> m.getHomeLocation().getId().equals(loc.getId()) && m.getStatus() == MemberStatus.ACTIVE)
                    .toList();
            if (locMembers.isEmpty()) {
                continue;
            }
            int targetBookings = Math.min(locMembers.size(), Math.max(4, (int) (schedule.getMaxCapacity() * (0.45 + random.nextDouble() * 0.45))));
            Set<Long> bookedMemberIds = new HashSet<>();
            for (int b = 0; b < targetBookings; b++) {
                Member member = locMembers.get(random.nextInt(locMembers.size()));
                if (!bookedMemberIds.add(member.getId())) {
                    continue;
                }
                int roll = random.nextInt(100);
                BookingStatus bStatus;
                if (schedule.getSessionDateIst().equals(todayIst)) {
                    bStatus = roll < 15 ? BookingStatus.CANCELLED : BookingStatus.BOOKED;
                } else if (roll < 14) {
                    bStatus = BookingStatus.CANCELLED;
                } else if (roll < 24) {
                    bStatus = BookingStatus.NO_SHOW;
                } else {
                    bStatus = BookingStatus.ATTENDED;
                }

                ClassBooking booking = new ClassBooking();
                booking.setSchedule(schedule);
                booking.setMember(member);
                booking.setLocation(loc);
                booking.setBookingStatus(bStatus);
                booking.setBookedAt(schedule.getStartTimeIst().minusSeconds(3600L * 6));
                booking.setCancelledAt(bStatus == BookingStatus.CANCELLED ? schedule.getStartTimeIst().minusSeconds(3600L * 2) : null);
                booking.setBusinessDateIst(schedule.getSessionDateIst());
                bookings.add(booking);

                if (bStatus == BookingStatus.ATTENDED) {
                    AttendanceRecord att = new AttendanceRecord();
                    att.setMember(member);
                    att.setLocation(loc);
                    att.setSchedule(schedule);
                    att.setAttendanceType(AttendanceType.CLASS_SESSION);
                    att.setCheckinAt(schedule.getStartTimeIst());
                    att.setCheckoutAt(schedule.getEndTimeIst());
                    att.setBusinessDateIst(schedule.getSessionDateIst());
                    att.setAttendanceStatus(AttendanceStatus.CHECKED_OUT);
                    attendanceRecords.add(att);
                }
            }

            // Add open gym-floor visits on the same day for GYM / HYBRID studios
            if (loc.getStudioType() != StudioType.YOGA_STUDIO && !schedule.getSessionDateIst().equals(todayIst)) {
                int walkins = 4 + random.nextInt(8);
                for (int w = 0; w < walkins; w++) {
                    Member member = locMembers.get(random.nextInt(locMembers.size()));
                    String floorKey = member.getId() + ":" + loc.getId() + ":" + schedule.getSessionDateIst();
                    if (!floorAttendedKeys.add(floorKey)) {
                        continue;
                    }
                    int hour = 6 + random.nextInt(15);
                    Instant checkin = ZonedDateTime.of(schedule.getSessionDateIst(), LocalTime.of(hour, 15), IndiaTimeUtils.IST_ZONE_ID).toInstant();
                    AttendanceRecord floor = new AttendanceRecord();
                    floor.setMember(member);
                    floor.setLocation(loc);
                    floor.setSchedule(null);
                    floor.setAttendanceType(AttendanceType.GYM_FLOOR);
                    floor.setCheckinAt(checkin);
                    floor.setCheckoutAt(checkin.plusSeconds(4200));
                    floor.setBusinessDateIst(schedule.getSessionDateIst());
                    floor.setAttendanceStatus(AttendanceStatus.CHECKED_OUT);
                    attendanceRecords.add(floor);
                }
            }
        }
        bookingRepository.saveAll(bookings);
        attendanceRepository.saveAll(attendanceRecords);

        return new SeedSummary(
                false,
                locations.size(),
                plans.size(),
                members.size(),
                subscriptions.size(),
                payments.size(),
                refunds.size(),
                classes.size(),
                schedules.size(),
                bookings.size(),
                attendanceRecords.size(),
                System.currentTimeMillis() - started
        );
    }

    private MemberSubscription buildSub(
            Member member,
            MembershipPlan plan,
            Location location,
            int seq,
            LocalDate startDate,
            LocalDate endDate,
            SubscriptionStatus status,
            boolean isRenewal,
            Instant cancelledAt,
            String cancelReason) {
        MemberSubscription sub = new MemberSubscription();
        sub.setMember(member);
        sub.setPlan(plan);
        sub.setLocation(location);
        sub.setSubscriptionCode(String.format("SUB-SEED-%06d", seq));
        sub.setStartDate(startDate);
        sub.setEndDate(endDate);
        sub.setStatus(status);
        sub.setAutoRenew(seq % 3 == 0);
        sub.setRenewal(isRenewal);
        sub.setCancelledAt(cancelledAt);
        sub.setCancellationReason(cancelReason);
        sub.setAgreedPriceInr(plan.getPriceInr());
        return sub;
    }

    private Payment buildPayment(
            MemberSubscription sub,
            int seq,
            LocalDate dateIst,
            PaymentMode mode,
            Random random) {
        boolean failed = random.nextInt(100) < 6;
        BigDecimal gross = sub.getAgreedPriceInr();
        BigDecimal discount = seq % 5 == 0
                ? gross.multiply(new BigDecimal("0.10")).setScale(2, RoundingMode.HALF_UP)
                : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        BigDecimal net = gross.subtract(discount).setScale(2, RoundingMode.HALF_UP);
        BigDecimal tax = net.multiply(new BigDecimal("18.00"))
                .divide(new BigDecimal("118.00"), 2, RoundingMode.HALF_UP);

        Instant paidInstant = ZonedDateTime.of(dateIst, LocalTime.of(9 + (seq % 11), (seq * 7) % 60), IndiaTimeUtils.IST_ZONE_ID).toInstant();

        Payment pay = new Payment();
        pay.setSubscription(sub);
        pay.setMember(sub.getMember());
        pay.setLocation(sub.getLocation());
        pay.setPaymentReference(String.format("PAY-SEED-%06d", seq));
        pay.setGrossAmountInr(gross);
        pay.setTaxAmountInr(tax);
        pay.setDiscountAmountInr(discount);
        pay.setNetPaidInr(net);
        pay.setPaymentMode(mode);
        pay.setPaymentStatus(failed ? PaymentStatus.FAILED : PaymentStatus.CAPTURED);
        pay.setPaidAt(failed ? null : paidInstant);
        pay.setBusinessDateIst(dateIst);
        pay.setReconciliationStatus(failed ? ReconciliationStatus.PENDING : ReconciliationStatus.RECONCILED);
        return pay;
    }

    private ClassSchedule buildSchedule(
            FitnessClass fc,
            Location loc,
            LocalDate dateIst,
            LocalTime startTime,
            String instructor,
            LocalDate todayIst) {
        Instant start = ZonedDateTime.of(dateIst, startTime, IndiaTimeUtils.IST_ZONE_ID).toInstant();
        Instant end = start.plusSeconds(fc.getDurationMinutes() * 60L);
        ClassSchedule s = new ClassSchedule();
        s.setFitnessClass(fc);
        s.setLocation(loc);
        s.setStudioRoom(fc.getCategory() == ClassCategory.YOGA ? "Shala Studio A" : "Main Turf Zone");
        s.setInstructorName(instructor);
        s.setSessionDateIst(dateIst);
        s.setStartTimeIst(start);
        s.setEndTimeIst(end);
        s.setMaxCapacity(fc.getDefaultCapacity());
        s.setScheduleStatus(dateIst.isBefore(todayIst) ? ScheduleStatus.COMPLETED : ScheduleStatus.SCHEDULED);
        return s;
    }
}
