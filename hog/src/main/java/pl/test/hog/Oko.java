package pl.test.hog;

import android.accessibilityservice.AccessibilityService;
import android.view.accessibility.AccessibilityEvent;

/** Udaje filtr ekranu z ułatwieniami dostępu: dostaje zdarzenia i nic z nimi nie robi. */
public class Oko extends AccessibilityService {
    @Override public void onAccessibilityEvent(AccessibilityEvent e) { }
    @Override public void onInterrupt() { }
    /** Ta sama apka, ale prosi tylko o zmianę okna. */
    public static class Lekkie extends Oko { }
}
