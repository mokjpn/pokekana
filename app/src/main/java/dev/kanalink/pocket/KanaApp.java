package dev.kanalink.pocket;

import android.app.Application;

public final class KanaApp extends Application {
    Shelf shelf;
    PlanHub plan;
    @Override public void onCreate() {
        super.onCreate();
        shelf=new Shelf(this);plan=new PlanHub(this);
    }
}
