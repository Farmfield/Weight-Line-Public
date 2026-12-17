package se.farmfield.weightline.report;

import org.json.JSONArray;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.time.DayOfWeek;
import java.util.*;

/** A bounded, locally filtered, deterministic representation of exported measurements. */
public final class HealthRecordSnapshot {
    public enum Period { ONE_WEEK, TWO_WEEKS, ONE_MONTH, THREE_MONTHS, SIX_MONTHS, ALL }
    public static final class Point {
        public final LocalDate date; public final double value;
        Point(LocalDate date, double value) { this.date=date; this.value=value; }
    }
    public final LocalDate start, endExclusive;
    public final ZoneId zone;
    public final String summary;
    public final Map<String,List<Point>> series;
    private static final String[] FIELDS={"sleep_min","sleep_session_min","deep_min","light_min","rem_min","awake_min","hr_avg_bpm","hr_min_bpm","hr_max_bpm","resting_hr_bpm","steps","hrv_rmssd_ms","weight_kg","kcal_in","kcal_out","workout_elapsed_min","distance_km","active_kcal","exercise_min","workout_count","workout_distance_km","workout_active_kcal","spo2_avg_pct","bp_sys_mmHg","bp_dia_mmHg","body_fat_pct","body_water_kg","lean_mass_kg","protein_g","carbs_g","fat_g","fiber_g","sugar_g","nutrition_records_count","protein_g_records_count","carbs_g_records_count","fat_g_records_count","fiber_g_records_count","sugar_g_records_count","bp_readings_count","hr_samples_count","hrv_readings_count","spo2_readings_count","bone_mass_kg","fat_mass_kg","body_water_pct"};
    private HealthRecordSnapshot(LocalDate start, LocalDate end, ZoneId zone, String summary, Map<String,List<Point>> series) {
        this.start=start; this.endExclusive=end; this.zone=zone; this.summary=summary; this.series=Collections.unmodifiableMap(series);
    }
    private static Map<String,Integer> headers(JSONArray rows, String dateColumn) {
        if(rows==null || rows.length()==0 || rows.optJSONArray(0)==null) throw new IllegalArgumentException("Missing table header");
        JSONArray row=rows.optJSONArray(0); Map<String,Integer> h=new HashMap<>();
        for(int i=0;i<row.length();i++) { String key=row.optString(i, "").trim(); if(!key.isEmpty() && h.put(key,i)!=null) throw new IllegalArgumentException("Duplicate header: "+key); }
        if(!h.containsKey(dateColumn)) throw new IllegalArgumentException("Missing date header: "+dateColumn);
        return h;
    }
    private static String cell(JSONArray row, Map<String,Integer> h, String field) {
        Integer i=h.get(field); if(i==null || i>=row.length() || row.isNull(i)) return "";
        return row.optString(i, "").trim();
    }
    private static LocalDate date(String s) {
        try { return LocalDate.parse(s); } catch(Exception ignored) {
            try { double n=Double.parseDouble(s); if(n>=1 && n<100000 && n==Math.floor(n)) return LocalDate.of(1899,12,30).plusDays((long)n); } catch(Exception ignoredAgain) { }
            return null;
        }
    }
    private static Double number(String s) {
        if(s.isEmpty()) return null;
        try { double n=Double.parseDouble(s); return Double.isFinite(n)?n:null; } catch(Exception e) { return null; }
    }
    private static LocalDate periodStart(Period p, LocalDate today) {
        switch(p) {
            case ONE_WEEK:return today.minusWeeks(1); case TWO_WEEKS:return today.minusWeeks(2);
            case ONE_MONTH:return today.minusDays(30); case THREE_MONTHS:return today.minusDays(90);
            case SIX_MONTHS:return today.minusDays(180); default:return null;
        }
    }
    /** Export dates are local to the zone stored by Health Bridge, not necessarily the device zone. */
    public static ZoneId resolveZone(JSONArray daily, JSONArray workouts) {
        ZoneId zone=null;
        for (JSONArray table : new JSONArray[]{daily,workouts}) {
            Map<String,Integer> h=headers(table, table==daily ? "date" : "local_date");
            for(int i=1;i<table.length();i++) {
                JSONArray row=table.optJSONArray(i); if(row==null) continue;
                String value=cell(row,h,"timezone"); if(value.isEmpty()) continue;
                ZoneId parsed; try { parsed=ZoneId.of(value); } catch(Exception e) { throw new IllegalArgumentException("Invalid export time zone"); }
                if(zone!=null && !zone.equals(parsed)) throw new IllegalArgumentException("Mixed export time zones");
                zone=parsed;
            }
        }
        return zone==null?ZoneId.systemDefault():zone;
    }
    public static HealthRecordSnapshot build(JSONArray daily, JSONArray workouts, Period period, LocalDate today) {
        return build(daily,workouts,null,period,today);
    }
    public static HealthRecordSnapshot build(JSONArray daily, JSONArray workouts, JSONArray measurements, Period period, LocalDate today) {
        return build(daily, workouts, measurements, period, today, null);
    }
    public static HealthRecordSnapshot build(JSONArray daily, JSONArray workouts, JSONArray measurements, Period period, LocalDate today, ZoneId zoneOverride) {
        Objects.requireNonNull(period); Objects.requireNonNull(today);
        ZoneId zone = zoneOverride != null ? zoneOverride : resolveZone(daily,workouts);
        Map<String,Integer> dh=headers(daily,"date"), wh=headers(workouts,"local_date");
        LocalDate requested=periodStart(period,today), earliest=null;
        Map<LocalDate,Map<String,Double>> days=new TreeMap<>(); int invalidDaily=0, shortSleep=0; double shortSleepMin=0;
        for(int i=1;i<daily.length();i++) {
            JSONArray row=daily.optJSONArray(i); if(row==null) continue;
            LocalDate d=date(cell(row,dh,"date")); if(d==null) { if(!cell(row,dh,"date").isEmpty()) invalidDaily++; continue; }
            if(!d.isBefore(today) || (requested!=null && d.isBefore(requested))) continue;
            Map<String,Double> values=new HashMap<>(); for(String f:FIELDS) { Double v=number(cell(row,dh,f)); if(v!=null) values.put(f,v); }
            Double asleep=values.get("sleep_min");
            if(asleep!=null && asleep>0 && asleep<180) {
                shortSleep++; shortSleepMin+=asleep;
                for(String f:new String[]{"sleep_min","sleep_session_min","deep_min","light_min","rem_min","awake_min"}) values.remove(f);
            }
            if(days.putIfAbsent(d,values)!=null) throw new IllegalArgumentException("Duplicate Daily date: "+d);
            if(earliest==null || d.isBefore(earliest)) earliest=d;
        }
        int invalidWorkouts=0, duplicateWorkouts=0; Set<String> ids=new HashSet<>();
        List<Workout> sessions=new ArrayList<>();
        for(int i=1;i<workouts.length();i++) {
            JSONArray row=workouts.optJSONArray(i); if(row==null) continue;
            LocalDate d=date(cell(row,wh,"local_date")); if(d==null) { if(!cell(row,wh,"local_date").isEmpty()) invalidWorkouts++; continue; }
            if(!d.isBefore(today) || (requested!=null && d.isBefore(requested))) continue;
            String id=cell(row,wh,"record_id"); if(!id.isEmpty()&&!ids.add(id)) { duplicateWorkouts++; continue; }
            sessions.add(new Workout(d,row,wh));
            if(earliest==null || d.isBefore(earliest)) earliest=d;
        }
        sessions.sort(Comparator.comparing((Workout w)->w.date).thenComparing(w->w.type));
        // All-history start must cover every local source, including Measurements records
        // dated earlier than the first Daily row or workout session.
        if (measurements!=null && measurements.length()>1) {
            Map<String,Integer> mh=headers(measurements,"local_date");
            for(int i=1;i<measurements.length();i++) {
                JSONArray row=measurements.optJSONArray(i); if(row==null) continue;
                LocalDate d=date(cell(row,mh,"local_date"));
                if(d==null || !d.isBefore(today) || (requested!=null && d.isBefore(requested))) continue;
                if(earliest==null || d.isBefore(earliest)) earliest=d;
            }
        }
        LocalDate start=requested!=null?requested:earliest;
        Map<String,List<Point>> series=new LinkedHashMap<>();
        for(String f:FIELDS) { List<Point> pts=new ArrayList<>(); for(Map.Entry<LocalDate,Map<String,Double>> e:days.entrySet()) { Double v=e.getValue().get(f); if(v!=null) pts.add(new Point(e.getKey(),v)); } series.put(f,Collections.unmodifiableList(pts)); }
        List<Point> weights=series.get("weight_kg"), trend=new ArrayList<>();
        for(int i=0,first=0;i<weights.size();i++) { Point p=weights.get(i); while(weights.get(first).date.isBefore(p.date.minusDays(6))) first++; double sum=0; for(int j=first;j<=i;j++) sum+=weights.get(j).value; trend.add(new Point(p.date,sum/(i-first+1))); }
        series.put("weight_trend_kg",Collections.unmodifiableList(trend));
        StringBuilder s=new StringBuilder();
        s.append("Completed calendar days in export zone ").append(zone).append(": ").append(start==null?"no available start date":start).append(" through ").append(today.minusDays(1)).append(" (end exclusive ").append(today).append(").\n");
        s.append("Daily rows: ").append(days.size()).append(" distinct dates; workout sessions starting in range: ").append(sessions.size()).append(".\n");
        if(duplicateWorkouts>0) s.append("Duplicate workout record IDs excluded: ").append(duplicateWorkouts).append(".\n");
        if(invalidDaily+invalidWorkouts>0) s.append("Rows with unparseable nonblank dates excluded: Daily ").append(invalidDaily).append(", Workouts ").append(invalidWorkouts).append(".\n");
        s.append("Units: sleep, exercise and workout elapsed are minutes; steps are steps; distance km; energy and calories kcal; heart rates bpm; HRV RMSSD ms; SpO2 and body fat percent; blood pressure mmHg; weight, lean mass and body water kg; nutrients grams; record counts are counts.\n");
        provenance(s,"Daily",daily,dh); provenance(s,"Workouts",workouts,wh);
        s.append("Blanks are unavailable, never inferred zero. Recorded food is a subtotal and may be incomplete even on logged days. Total burn includes active and workout calories; do not add them. Daily workout minutes are split at midnight; session totals use start dates. Nutrient subtotals can have partial record coverage.\n");
        if(shortSleep>0) s.append("Short sleep records under 180 minutes (n=").append(shortSleep).append(", ").append(fmt(shortSleepMin)).append(" min total) were treated as naps or incomplete captures and excluded from nightly sleep and stage averages. They remain in Measurements.\n");
        for(String f:FIELDS) describe(s,f,series.get(f),start,today);
        double net=0; int paired=0; for(Map<String,Double> v:days.values()) if(v.containsKey("kcal_in")&&v.containsKey("kcal_out")) {net+=v.get("kcal_in")-v.get("kcal_out");paired++;}
        s.append("Paired same-day recorded intake minus total burn: ").append(paired).append(" days"); if(paired>0)s.append(", mean ").append(fmt(net/paired)).append(" kcal/day"); s.append("; logged intake may be incomplete.\n");
        if(weights.size()>=2) { Point a=weights.get(0), b=weights.get(weights.size()-1); s.append("Weight first/last measured days: ").append(a.date).append(" ").append(fmt(a.value)).append(" kg; ").append(b.date).append(" ").append(fmt(b.value)).append(" kg; change ").append(fmt(b.value-a.value)).append(" kg over ").append(ChronoUnit.DAYS.between(a.date,b.date)).append(" calendar days.\n"); }
        s.append("7-calendar-day trailing weight mean uses actual measured days only, plotted only on measurement dates; no interpolation.\n");
        if(start!=null && start.isBefore(today.minusDays(1))) {
            LocalDate mid=start.plusDays(ChronoUnit.DAYS.between(start,today)/2); s.append("First and second calendar halves (means of measured days):\n");
            for(String f:new String[]{"weight_kg","kcal_in","kcal_out","steps","sleep_min","resting_hr_bpm","workout_elapsed_min"}) {
                double a=0,b=0;int na=0,nb=0;for(Point p:series.get(f)) if(p.date.isBefore(mid)){a+=p.value;na++;}else{b+=p.value;nb++;}
                s.append(f).append(" first n=").append(na);if(na>0)s.append(" mean=").append(fmt(a/na));s.append(" second n=").append(nb);if(nb>0)s.append(" mean=").append(fmt(b/nb));s.append("\n");
            }
        }
        boolean shortRange=start!=null && ChronoUnit.DAYS.between(start,today)<=31;
        boolean monthly=start!=null && ChronoUnit.DAYS.between(start,today)>728;
        Map<LocalDate,List<LocalDate>> groups=new TreeMap<>();
        for(LocalDate d:days.keySet()) { LocalDate key=shortRange?d:monthly?d.withDayOfMonth(1):d.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)); groups.computeIfAbsent(key,k->new ArrayList<>()).add(d); }
        s.append(shortRange?"Daily values":monthly?"Monthly aggregates":"Weekly aggregates").append(" (all selected source dates represented; mean/min/max use available daily values):\n");
        for(Map.Entry<LocalDate,List<LocalDate>> group:groups.entrySet()) {
            List<LocalDate> dates=group.getValue(); s.append(shortRange?"day ":monthly?"month ":"week ").append(group.getKey()).append(" source dates ").append(dates.get(0)).append("..").append(dates.get(dates.size()-1)).append(" (").append(dates.size()).append(" days)");
            for(String f:FIELDS) { double sum=0,min=Double.POSITIVE_INFINITY,max=Double.NEGATIVE_INFINITY; int count=0; LocalDate minDate=null,maxDate=null;
                for(LocalDate d:dates) { Double v=days.get(d).get(f); if(v!=null){sum+=v;count++;if(v<min){min=v;minDate=d;}if(v>max){max=v;maxDate=d;}} }
                if(count>0) { s.append("; ").append(f).append(" n=").append(count).append(" mean=").append(fmt(sum/count)); if(!shortRange)s.append(" min=").append(fmt(min)).append("@").append(minDate).append(" max=").append(fmt(max)).append("@").append(maxDate); }
            } s.append("\n");
        }
        workoutSummary(s,sessions,shortRange,monthly);
        foodSummary(s,measurements,requested,today);
        appendPreviousPeriod(s, daily, dh, days, period, requested);
        if(s.length()>190000) throw new IllegalArgumentException("Selected history is too large to summarize safely; choose a shorter period.");
        return new HealthRecordSnapshot(start,today,zone,s.toString(),series);
    }
    private static void appendPreviousPeriod(StringBuilder out, JSONArray daily, Map<String,Integer> h,
            Map<LocalDate,Map<String,Double>> selected, Period period, LocalDate selectedStart) {
        if (selectedStart == null || period == Period.ALL) return;
        LocalDate previousStart = periodStart(period, selectedStart);
        Map<LocalDate,Map<String,Double>> previous = new TreeMap<>();
        for (int i=1;i<daily.length();i++) {
            JSONArray row = daily.optJSONArray(i); if (row == null) continue;
            LocalDate d = date(cell(row,h,"date"));
            if (d == null || d.isBefore(previousStart) || !d.isBefore(selectedStart)) continue;
            Map<String,Double> values = new HashMap<>();
            for (String field : FIELDS) { Double value=number(cell(row,h,field)); if(value!=null)values.put(field,value); }
            Double asleep=values.get("sleep_min");
            if(asleep!=null && asleep>0 && asleep<180) {
                for(String f:new String[]{"sleep_min","sleep_session_min","deep_min","light_min","rem_min","awake_min"}) values.remove(f);
            }
            if (previous.putIfAbsent(d,values)!=null) throw new IllegalArgumentException("Duplicate comparison-period Daily date: "+d);
        }
        out.append("\nPREVIOUS PERIOD: ").append(previousStart).append(" through ").append(selectedStart.minusDays(1))
            .append("; comparison context only, excluded from selected-period charts and totals. Daily source dates=").append(previous.size()).append(".\n");
        if (previous.isEmpty()) { out.append("No prior-period measurements available; do not infer a baseline.\n"); return; }
        out.append("Differences below compare means on actually measured days; coverage can differ, and these are observations rather than causal effects. Calendar-month windows may have different day counts. Sleep records under 180 minutes are excluded from both periods.\n");
        for (String field : FIELDS) {
            double oldSum=0,newSum=0;int oldCount=0,newCount=0;
            for(Map<String,Double> values:previous.values())if(values.containsKey(field)){oldSum+=values.get(field);oldCount++;}
            for(Map<String,Double> values:selected.values())if(values.containsKey(field)){newSum+=values.get(field);newCount++;}
            if(oldCount==0)continue;
            out.append(field).append(" prior_n=").append(oldCount).append(" prior_mean=").append(fmt(oldSum/oldCount)).append(" selected_n=").append(newCount);
            if(newCount>0)out.append(" selected_mean=").append(fmt(newSum/newCount)).append(" change_in_mean=").append(fmt(newSum/newCount-oldSum/oldCount));
            out.append('\n');
        }
    }
    private static final class Workout {
        final LocalDate date; final String type,status,energyStatus; final Double elapsed,energy,hr,distance,hrCount,energyObserved,distanceObserved,energyExcluded,distanceExcluded;
        Workout(LocalDate d, JSONArray row, Map<String,Integer> h) {
            date=d; String t=cell(row,h,"activity"); if(t.isEmpty())t=cell(row,h,"exercise_type"); type=clean(t.isEmpty()?"unknown":t);
            status=clean(cell(row,h,"distance_status")); energyStatus=clean(cell(row,h,"energy_status"));
            elapsed=number(cell(row,h,"elapsed_min")); energy=number(cell(row,h,"active_kcal")); hr=number(cell(row,h,"hr_avg_bpm")); distance=number(cell(row,h,"distance_km")); hrCount=number(cell(row,h,"hr_samples_count")); energyObserved=number(cell(row,h,"energy_observed_min")); distanceObserved=number(cell(row,h,"distance_observed_min")); energyExcluded=number(cell(row,h,"energy_excluded_boundary_records")); distanceExcluded=number(cell(row,h,"distance_excluded_boundary_records"));
        }
    }
    private static String clean(String s) { return s.replace('\n',' ').replace('\r',' ').substring(0,Math.min(s.length(),80)); }
    private static void workoutSummary(StringBuilder s,List<Workout> sessions,boolean daily,boolean monthly) {
        Map<String,List<Workout>> groups=new TreeMap<>(); for(Workout w:sessions) {
            LocalDate period=daily?w.date:monthly?w.date.withDayOfMonth(1):w.date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
            groups.computeIfAbsent(period+" / "+w.type,k->new ArrayList<>()).add(w);
        }
        s.append("Workout summaries by ").append(daily?"date":monthly?"month":"week").append(" and activity, using session start date (elapsed includes pauses; HR is a sample mean, energy/distance can be partial):\n");
        for(Map.Entry<String,List<Workout>> entry:groups.entrySet()) {
            double duration=0,energy=0,hr=0,dist=0,samples=0,energyObserved=0,distanceObserved=0,energyExcluded=0,distanceExcluded=0; int nd=0,ne=0,nh=0,nr=0; Map<String,Integer> statuses=new TreeMap<>();
            for(Workout w:entry.getValue()) {if(w.elapsed!=null){duration+=w.elapsed;nd++;}if(w.energy!=null){energy+=w.energy;ne++;}if(w.hr!=null){hr+=w.hr;nh++;}if(w.distance!=null){dist+=w.distance;nr++;}if(w.hrCount!=null)samples+=w.hrCount;if(w.energyObserved!=null)energyObserved+=w.energyObserved;if(w.distanceObserved!=null)distanceObserved+=w.distanceObserved;if(w.energyExcluded!=null)energyExcluded+=w.energyExcluded;if(w.distanceExcluded!=null)distanceExcluded+=w.distanceExcluded; String status="energy:"+(w.energyStatus.isEmpty()?"unknown":w.energyStatus)+", distance:"+(w.status.isEmpty()?"unknown":w.status);statuses.put(status,statuses.getOrDefault(status,0)+1);}
            s.append(entry.getKey()).append(" sessions=").append(entry.getValue().size()).append(" elapsed_min_sum=").append(nd==0?"unavailable":fmt(duration)).append(" n=").append(nd).append(" energy_kcal_subtotal=").append(ne==0?"unavailable":fmt(energy)).append(" n=").append(ne).append(" distance_km_subtotal=").append(nr==0?"unavailable":fmt(dist)).append(" n=").append(nr).append(" hr_session_mean_n=").append(nh);if(nh>0)s.append(" mean_bpm=").append(fmt(hr/nh));s.append(" hr_samples=").append(fmt(samples)).append(" energy_observed_min=").append(fmt(energyObserved)).append(" distance_observed_min=").append(fmt(distanceObserved)).append(" energy_boundary_excluded=").append(fmt(energyExcluded)).append(" distance_boundary_excluded=").append(fmt(distanceExcluded)).append(" statuses=").append(statuses).append("\n");
        }
    }
    private static void provenance(StringBuilder s,String label,JSONArray rows,Map<String,Integer> h) {
        java.time.Instant oldest=null,newest=null; int known=0,invalid=0;
        for(int i=1;i<rows.length();i++) {JSONArray row=rows.optJSONArray(i);if(row==null)continue;String value=cell(row,h,"last_synced_at");if(value.isEmpty())continue;
            try {java.time.Instant t=java.time.Instant.parse(value);known++;if(oldest==null||t.isBefore(oldest))oldest=t;if(newest==null||t.isAfter(newest))newest=t;}catch(Exception e){invalid++;}
        }
        s.append(label).append(" export last_synced_at provenance, whole table: ").append(known).append(" parseable timestamps");
        if(known>0)s.append(", oldest ").append(oldest).append(", newest ").append(newest);else s.append(", unavailable");
        if(invalid>0)s.append(", invalid ").append(invalid);s.append(". Timestamps are export times, not proof all source data are current.\n");
    }
    private static final String[] FOOD_FIELDS={"kcal","protein_g","carbs_g","fat_g","fiber_g","sugar_g"};
    private static final class Food {
        int records; final double[] sums=new double[FOOD_FIELDS.length]; final int[] counts=new int[FOOD_FIELDS.length];
        void add(JSONArray row,Map<String,Integer> h) {records++;for(int i=0;i<FOOD_FIELDS.length;i++){Double value=number(cell(row,h,FOOD_FIELDS[i]));if(value!=null){sums[i]+=value;counts[i]++;}}}
    }
    private static void appendFood(StringBuilder s, String label, Food food) {
        s.append(label).append(" records=").append(food.records);
        for (int j = 0; j < FOOD_FIELDS.length; j++) {
            s.append(" ").append(FOOD_FIELDS[j]).append("_subtotal=")
                .append(food.counts[j] == 0 ? "unavailable" : fmt(food.sums[j]))
                .append(" n=").append(food.counts[j]);
        }
        s.append("\n");
    }
    private static void foodSummary(StringBuilder s, JSONArray measurements, LocalDate start,LocalDate today) {
        if(measurements==null) { s.append("Food names unavailable: Measurements tab not supplied.\n"); return; }
        Map<String,Integer> h=headers(measurements,"local_date"); if(!h.containsKey("type")) throw new IllegalArgumentException("Missing Measurements type header");
        provenance(s,"Measurements",measurements,h);
        Map<String,Food> foods=new TreeMap<>(); int records=0; Food unnamed=new Food(); Set<String> ids=new HashSet<>();
        for(int i=1;i<measurements.length();i++) { JSONArray row=measurements.optJSONArray(i);if(row==null || !"nutrition".equalsIgnoreCase(cell(row,h,"type")))continue;
            LocalDate d=date(cell(row,h,"local_date"));if(d==null||!d.isBefore(today)||(start!=null&&d.isBefore(start)))continue;
            String id=cell(row,h,"record_id");if(!id.isEmpty()&&!ids.add(id))continue; records++;String name=clean(cell(row,h,"name"));(name.isEmpty() ? unnamed : foods.computeIfAbsent(name,k->new Food())).add(row,h);
        }
        s.append("Nutrition records: ").append(records).append("; unnamed ").append(unnamed.records).append(". Food names are logged record names, not proof of complete diet; nutrient subtotals may be incomplete.\n");
        List<Map.Entry<String,Food>> ranked=new ArrayList<>(foods.entrySet()); ranked.sort(Comparator.<Map.Entry<String,Food>>comparingInt(e->e.getValue().records).reversed().thenComparing(Map.Entry::getKey));
        if (unnamed.records > 0) appendFood(s, "Unnamed meals", unnamed);
        int other = 0;
        for (int i = 0; i < ranked.size(); i++) {
            Map.Entry<String,Food> entry = ranked.get(i);
            if (i < 40) appendFood(s, "food " + entry.getKey(), entry.getValue());
            else other += entry.getValue().records;
        }
        if(other>0)s.append("Other named food records omitted from name breakdown: ").append(other).append(" across ").append(ranked.size()-40).append(" names; included in total.\n");
    }
    private static void describe(StringBuilder s,String field,List<Point> points,LocalDate start,LocalDate end) {
        s.append(field).append(": ").append(points.size()).append(" measured days");
        if(start!=null) s.append(" / ").append(ChronoUnit.DAYS.between(start,end)).append(" calendar days");
        if(!points.isEmpty()) { double sum=0;for(Point p:points)sum+=p.value; s.append(", mean ").append(fmt(sum/points.size())).append(", first ").append(points.get(0).date).append(", last ").append(points.get(points.size()-1).date); }
        s.append("\n");
    }
    private static String fmt(double v){return String.format(Locale.ROOT,"%.2f",v);}
}
