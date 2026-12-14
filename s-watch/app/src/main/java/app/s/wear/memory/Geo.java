package app.s.wear.memory;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Address;
import android.location.Geocoder;
import android.location.Location;

import com.google.android.gms.location.LocationServices;
import com.google.android.gms.location.Priority;
import com.google.android.gms.tasks.CancellationTokenSource;
import com.google.android.gms.tasks.Tasks;

import org.json.JSONObject;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/** The watch's position through Google Play location services (Fused Location), read once per request. */
public final class Geo {
    private Geo() {}

    public static boolean allowed(Context c) {
        return c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                || c.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    /** Blocking; call from a worker thread. Returns lat, lon, accuracy_m, age_s and a place name when the platform can name it. */
    @SuppressWarnings("MissingPermission")
    public static JSONObject current(Context c) throws Exception {
        if (!allowed(c)) return new JSONObject().put("error", "location_permission").put("hint", "The watch asked the user for location access; retry after they allow it.");
        CancellationTokenSource cts = new CancellationTokenSource();
        Location l;
        try {
            l = Tasks.await(LocationServices.getFusedLocationProviderClient(c).getCurrentLocation(Priority.PRIORITY_BALANCED_POWER_ACCURACY, cts.getToken()), 12, TimeUnit.SECONDS);
        } catch (java.util.concurrent.TimeoutException e) {
            cts.cancel();
            l = null;
        }
        if (l == null) l = Tasks.await(LocationServices.getFusedLocationProviderClient(c).getLastLocation(), 3, TimeUnit.SECONDS);
        if (l == null) return new JSONObject().put("error", "no_fix").put("hint", "No position yet; the phone or GPS may be off.");
        JSONObject o = new JSONObject().put("lat", round(l.getLatitude())).put("lon", round(l.getLongitude()))
                .put("accuracy_m", Math.round(l.getAccuracy())).put("age_s", Math.max(0, (System.currentTimeMillis() - l.getTime()) / 1000));
        try {
            if (Geocoder.isPresent()) {
                @SuppressWarnings("deprecation") List<Address> a = new Geocoder(c, Locale.getDefault()).getFromLocation(l.getLatitude(), l.getLongitude(), 1);
                if (a != null && !a.isEmpty()) {
                    Address x = a.get(0);
                    StringBuilder sb = new StringBuilder();
                    for (String p : new String[]{x.getAdminArea(), x.getLocality(), x.getSubLocality(), x.getThoroughfare()}) if (p != null && sb.indexOf(p) < 0) { if (sb.length() > 0) sb.append(' '); sb.append(p); }
                    if (sb.length() > 0) o.put("place", sb.toString());
                }
            }
        } catch (Exception ignored) {}
        return o;
    }

    static double round(double v) { return Math.round(v * 1e6) / 1e6; }
}
