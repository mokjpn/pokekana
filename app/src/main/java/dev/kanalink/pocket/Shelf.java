package dev.kanalink.pocket;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.*;
import android.os.Handler;
import android.os.Looper;
import dev.kanalink.pocket.core.Book;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

/** Per-application lifetime. Only worker threads touch the SQLite snapshots. */
final class Shelf extends SQLiteOpenHelper {
    final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final Map<String,Book> loaded=new HashMap<>();
    private final Handler main=new Handler(Looper.getMainLooper());
    Runnable observer;
    private final Context context;

    static String prefs(int slot){return slot==0?"prefs":"prefs-"+slot;}
    Shelf(Context c) { this(c,0); }
    Shelf(Context c,int slot) {
        super(c,slot==0?"shelf.db":"shelf-"+slot+".db",null,1);
        context=c;this.slot=slot;
    }
    private final int slot;
    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE books(id TEXT PRIMARY KEY,title TEXT NOT NULL,data BLOB NOT NULL,updated INTEGER NOT NULL)");
    }
    @Override public void onUpgrade(SQLiteDatabase db,int a,int b) { throw new IllegalStateException("unsupported version"); }

    private void notifyReader() { main.post(()->{ if(observer!=null)observer.run(); }); }
    private Book.Save store(String id,String name) {
        return data->{
            ContentValues values=new ContentValues();
            values.put("id",id); values.put("title",name); values.put("data",data);
            values.put("updated",System.currentTimeMillis());
            try {
                if(getWritableDatabase().insertWithOnConflict("books",null,values,SQLiteDatabase.CONFLICT_REPLACE)<0)
                    throw new IOException("save");
            } catch (RuntimeException failure) { throw new IOException("save",failure); }
        };
    }

    static class Entry {
        final String id,name;
        Entry(String id,String name){this.id=id;this.name=name;}
    }
    List<Entry> list() {
        List<Entry> out=new ArrayList<>();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT id,title FROM books ORDER BY updated DESC,id",null)){
            while(c.moveToNext())out.add(new Entry(c.getString(0),c.getString(1)));
        }
        return out;
    }
    Book current() throws IOException {
        List<Entry> items=list();
        if(items.isEmpty())return create("最初の会話");
        String selected=context.getSharedPreferences(prefs(slot),0).getString("book",null);
        for (Entry e:items) if (e.id.equals(selected))return open(e.id);
        return open(items.get(0).id);
    }
    Book create(String name)throws IOException {
        if(list().size()>=32) throw new IllegalArgumentException("会話は 32 件までです");
        String id=Book.newId();
        Book b=Book.create(id,name,store(id,name.trim()),this::notifyReader);
        loaded.put(id,b);
        return b;
    }
    Book open(String id) throws IOException {
        Book cached=loaded.get(id);
        if(cached!=null)return cached;
        try(Cursor c=getReadableDatabase().rawQuery("SELECT title,data FROM books WHERE id=?",new String[]{id})){
            if(!c.moveToFirst())throw new IOException("missing");
            Book b=Book.restore(id,c.getBlob(1),store(id,c.getString(0)),this::notifyReader);
            loaded.put(id,b);
            return b;
        }
    }
    Book delete(Book b) throws IOException {
        if (b.waiting()) throw new IllegalArgumentException("回答の処理中は削除できません");
        getWritableDatabase().delete("books","id=?",new String[]{b.id});
        loaded.remove(b.id);
        return current();
    }
}
