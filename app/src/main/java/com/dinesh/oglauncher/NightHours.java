package com.dinesh.oglauncher;

import java.util.Calendar;

/** One definition of "night" for the screensaver and automatic night mode. */
final class NightHours {

    private static final int START_HOUR = 22;
    private static final int END_HOUR = 6;

    private NightHours() {
    }

    static boolean isNight() {
        int hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        return hour >= START_HOUR || hour < END_HOUR;
    }
}
