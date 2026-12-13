package app.s.wear;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * "Measure everything": runs every supported Samsung tracker within the SDK's rules.
 *  - continuous trackers (PPG, heart rate + IBI, skin temperature, EDA, accelerometer) run together;
 *  - on-demand trackers (ECG, SpO2, BIA / MF-BIA, skin temperature, 100 Hz PPG) run one at a time for ~30 s, in the
 *    foreground, with the continuous trackers paused (the SDK warns that overlapping produces invalid values);
 *  - afterwards the continuous set resumes.
 */
final class SensorPlan {
    interface Io { void start(String tracker); void stop(String tracker); void prompt(String tracker, String instruction, int seconds); void done(); }

    static final List<String> CONTINUOUS = Arrays.asList("PPG_CONTINUOUS", "HEART_RATE_CONTINUOUS", "ACCELEROMETER_CONTINUOUS");
    static final List<String> ON_DEMAND = Arrays.asList("ECG_ON_DEMAND");
    static final int SECONDS = 30;

    final List<String> continuous = new ArrayList<>(), queue = new ArrayList<>();
    String current;
    private final Io io;

    SensorPlan(Io io) { this.io = io; }

    /** Plan from the core trackers the watch reports; everything else comes from the body network. */
    void begin(List<String> supported, boolean includeOnDemand) {
        continuous.clear(); queue.clear(); current = null;
        for (String t : CONTINUOUS) if (supported.contains(t)) continuous.add(t);
        if (includeOnDemand) for (String t : ON_DEMAND) {
            if (!supported.contains(t)) continue;
            queue.add(t);
        }
        for (String t : continuous) io.start(t);
        if (queue.isEmpty()) io.done();
    }

    /** Next on-demand measurement (user pressed "start"); continuous trackers pause while it runs. */
    boolean next() {
        if (current != null) finishCurrent();
        if (queue.isEmpty()) return false;
        current = queue.remove(0);
        for (String t : continuous) io.stop(t);
        io.prompt(current, instruction(current), SECONDS);
        io.start(current);
        return true;
    }

    /** Called when the on-demand window ends (timer) or the user skips. */
    void finishCurrent() {
        if (current == null) return;
        io.stop(current); current = null;
        for (String t : continuous) io.start(t);
        if (queue.isEmpty()) io.done();
    }

    void stopAll() { if (current != null) io.stop(current); current = null; for (String t : continuous) io.stop(t); queue.clear(); }

    static String instruction(String t) {
        switch (t) {
            case "ECG_ON_DEMAND": return Txt.s(R.string.t_sensor_29daef);
        }
        return "";
    }
}
