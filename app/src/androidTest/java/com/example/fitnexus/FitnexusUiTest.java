package com.example.fitnexus;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.hamcrest.Matchers.containsString;

import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class FitnexusUiTest {

    @Rule
    public ActivityScenarioRule<MainActivity> activityRule =
            new ActivityScenarioRule<>(MainActivity.class);

    @Test
    public void bottomNavigation_switchesAllFiveBiTabs() {
        onView(withId(R.id.tvAppTitle)).check(matches(withText("FITNEXUS")));
        onView(withId(R.id.globalFilterBar)).check(matches(isDisplayed()));
        onView(withId(R.id.chipGroupDatePresets)).check(matches(isDisplayed()));

        onView(withId(R.id.nav_revenue)).perform(click());
        onView(withText("Revenue Analytics")).check(matches(isDisplayed()));

        onView(withId(R.id.nav_memberships)).perform(click());
        onView(withText("Memberships & Churn")).check(matches(isDisplayed()));

        onView(withId(R.id.nav_attendance)).perform(click());
        onView(withText("Attendance & Utilization")).check(matches(isDisplayed()));

        onView(withId(R.id.nav_sync)).perform(click());
        onView(withText("Sync & Data Consistency")).check(matches(isDisplayed()));
        onView(withId(R.id.tvSyncServerUrl)).check(matches(withText(containsString("8080"))));

        onView(withId(R.id.nav_dashboard)).perform(click());
        onView(withId(R.id.globalFilterBar)).check(matches(isDisplayed()));
    }
}
