package com.xingmu.tv;

import android.content.Context;

import androidx.multidex.MultiDex;
import androidx.multidex.MultiDexApplication;

import com.xingmu.tv.data.Repo;

public class App extends MultiDexApplication {

    private static App instance;
    private Repo repo;

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(base);
        MultiDex.install(this);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        repo = new Repo(this);
    }

    public static App get() {
        return instance;
    }

    public static Repo repo() {
        return instance.repo;
    }
}
