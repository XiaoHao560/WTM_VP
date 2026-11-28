package com.xiaohao.wtm.vp.manager;

import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.Map;

/** 使用 SQLite 在主进程与后台监控进程之间共享应用状态 */
public final class AppDataStore {
    private static final String DATABASE_NAME = "wtm_vp_shared.db";
    private static final int DATABASE_VERSION = 1;
    private static final String TABLE_VALUES = "app_values";
    private static final String COLUMN_KEY = "entry_key";
    private static final String COLUMN_VALUE = "entry_value";
    private static final String KEY_MIGRATION = "_system.legacy_preferences_migrated";

    private static volatile DatabaseHelper databaseHelper;
    private static volatile boolean legacyPreferencesMigrated;

    private final DatabaseHelper helper;

    public AppDataStore(Context context) {
        Context appContext = context.getApplicationContext();
        helper = getDatabaseHelper(appContext);
        migrateLegacyPreferences(appContext);
    }

    public String getString(String key, String defaultValue) {
        String value = getValue(key);
        return value == null ? defaultValue : value;
    }

    public boolean getBoolean(String key, boolean defaultValue) {
        String value = getValue(key);
        return value == null ? defaultValue : Boolean.parseBoolean(value);
    }

    public int getInt(String key, int defaultValue) {
        String value = getValue(key);
        if (value == null) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException ignored) {
            return defaultValue;
        }
    }

    public void putString(String key, String value) {
        putValue(key, value == null ? "" : value);
    }

    public void putBoolean(String key, boolean value) {
        putValue(key, Boolean.toString(value));
    }

    public void putInt(String key, int value) {
        putValue(key, Integer.toString(value));
    }

    /** 将同一状态变更涉及的多个键放入同一事务，避免跨进程读取到中间状态 */
    public void putValues(String[] keys, String[] values) {
        if (keys == null || values == null || keys.length != values.length) {
            throw new IllegalArgumentException("状态键和值的数量不一致");
        }
        SQLiteDatabase database = helper.getWritableDatabase();
        database.beginTransaction();
        try {
            for (int i = 0; i < keys.length; i++) {
                insertValue(database, keys[i], values[i] == null ? "" : values[i]);
            }
            database.setTransactionSuccessful();
        } finally {
            database.endTransaction();
        }
    }

    private String getValue(String key) {
        try (Cursor cursor = helper.getReadableDatabase().query(
                TABLE_VALUES,
                new String[]{COLUMN_VALUE},
                COLUMN_KEY + "=?",
                new String[]{key},
                null,
                null,
                null)) {
            return cursor.moveToFirst() ? cursor.getString(0) : null;
        }
    }

    private void putValue(String key, String value) {
        insertValue(helper.getWritableDatabase(), key, value);
    }

    private void insertValue(SQLiteDatabase database, String key, String value) {
        ContentValues contentValues = new ContentValues();
        contentValues.put(COLUMN_KEY, key);
        contentValues.put(COLUMN_VALUE, value);
        database.insertWithOnConflict(TABLE_VALUES, null, contentValues, SQLiteDatabase.CONFLICT_REPLACE);
    }

    /** 首次升级时迁移旧版 SharedPreferences，迁移标记与数据写入处于同一事务 */
    private void migrateLegacyPreferences(Context context) {
        if (legacyPreferencesMigrated) {
            return;
        }
        synchronized (AppDataStore.class) {
            if (legacyPreferencesMigrated) {
                return;
            }
            SQLiteDatabase database = helper.getWritableDatabase();
            database.beginTransaction();
            try {
                if (getValueFromDatabase(database, KEY_MIGRATION) == null) {
                    copyPreferences(database, context, "wtm_vp_state", "state.");
                    copyPreferences(database, context, "wtm_vp_voicepacks", "voicepacks.");
                    insertValue(database, KEY_MIGRATION, "true");
                }
                database.setTransactionSuccessful();
                legacyPreferencesMigrated = true;
            } finally {
                database.endTransaction();
            }
        }
    }

    private void copyPreferences(SQLiteDatabase database, Context context, String preferenceName,
                                 String keyPrefix) {
        SharedPreferences preferences = context.getSharedPreferences(preferenceName, Context.MODE_PRIVATE);
        for (Map.Entry<String, ?> entry : preferences.getAll().entrySet()) {
            Object value = entry.getValue();
            if (value instanceof String || value instanceof Boolean || value instanceof Number) {
                insertValue(database, keyPrefix + entry.getKey(), String.valueOf(value));
            }
        }
    }

    private String getValueFromDatabase(SQLiteDatabase database, String key) {
        try (Cursor cursor = database.query(
                TABLE_VALUES,
                new String[]{COLUMN_VALUE},
                COLUMN_KEY + "=?",
                new String[]{key},
                null,
                null,
                null)) {
            return cursor.moveToFirst() ? cursor.getString(0) : null;
        }
    }

    private static DatabaseHelper getDatabaseHelper(Context context) {
        if (databaseHelper == null) {
            synchronized (AppDataStore.class) {
                if (databaseHelper == null) {
                    databaseHelper = new DatabaseHelper(context);
                }
            }
        }
        return databaseHelper;
    }

    /** SQLite 负责跨进程文件锁与提交可见性，不依赖 SharedPreferences 的进程内缓存 */
    private static final class DatabaseHelper extends SQLiteOpenHelper {
        DatabaseHelper(Context context) {
            super(context, DATABASE_NAME, null, DATABASE_VERSION);
        }

        @Override
        public void onCreate(SQLiteDatabase database) {
            database.execSQL("CREATE TABLE " + TABLE_VALUES + " ("
                    + COLUMN_KEY + " TEXT PRIMARY KEY NOT NULL, "
                    + COLUMN_VALUE + " TEXT NOT NULL)");
        }

        @Override
        public void onUpgrade(SQLiteDatabase database, int oldVersion, int newVersion) {
            // 后续数据库结构升级在此执行，保留已有状态数据
        }
    }
}
