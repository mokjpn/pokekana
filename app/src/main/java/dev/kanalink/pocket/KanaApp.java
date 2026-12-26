package dev.kanalink.pocket;

import android.app.Application;
import java.util.HashMap;

public final class KanaApp extends Application {
    // Initialized on the main thread only after the local privacy gate.
    private final HashMap<Integer,Shelf> shelves=new HashMap<>();
    private PlanHub plan;
    PlanHub hub(){
        if(plan==null)plan=new PlanHub(this);
        return plan;
    }
    Shelf shelf(int slot){return shelves.computeIfAbsent(slot,i->new Shelf(this,i));}
}
