package com.akshaykadam.pixelboard.extension.govorun;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.util.Log;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.HashSet;

/**
 * Registers a pinnable "Govorun" toolbar/menu button inside Gboard's AccessPointsPanel,
 * reusing the exact same verified reflection targets as GboardRamblerVerbatimAccessPointRuntime.
 */
public final class GboardGovorunAccessPointRuntime {
    private static final String TAG = "PixelBoardGovorunAP";
    private static final String ACCESS_POINT_ID = "pixelboard_govorun";
    private static final String LABEL_SHORT = "Govorun";
    private static final int MENU_HOLDER_ID_1883 = 0x7f0b2a6b;
    private static final int DEFAULT_MENU_HOLDER_ID_18610 = 0x7f0b2a2f;

    private static final String[][] ACCESS_POINT_TARGETS = new String[][]{
            {"mvd", "muy", "mvp"}, // Gboard 18.8.3
            {"pzl", "pzg", "pzw"}, // Gboard 18.6.10
            {"mmm", "mmh", "mmw"}, // Gboard 18.6.3
            {"mtr", "mtm", "mub"}, // Gboard 18.5.3
    };

    private static volatile Icon cachedIcon;
    private static volatile ResolvedClasses cachedClasses;
    private static volatile boolean resolutionAttempted;

    private static final class ResolvedClasses {
        final Class<?> defClass;
        final Method builderFactory;
        final Method setId;
        final Method setExtra;
        final Method setOnClick;
        final Method build;
        final Method notifyUpdate;
        final Field builderIconField;
        final Field[] builderStringFields;

        ResolvedClasses(
                Class<?> defClass,
                Method builderFactory,
                Method setId,
                Method setExtra,
                Method setOnClick,
                Method build,
                Method notifyUpdate,
                Field builderIconField,
                Field[] builderStringFields) {
            this.defClass = defClass;
            this.builderFactory = builderFactory;
            this.setId = setId;
            this.setExtra = setExtra;
            this.setOnClick = setOnClick;
            this.build = build;
            this.notifyUpdate = notifyUpdate;
            this.builderIconField = builderIconField;
            this.builderStringFields = builderStringFields;
        }
    }

    private GboardGovorunAccessPointRuntime() {
    }

    public static void syncAccessPoint(Context context, boolean listening) {
        if (context == null || !GboardGovorunSettings.isEnabled(context)) {
            return;
        }
        try {
            Context appContext = context.getApplicationContext();
            if (appContext == null) {
                appContext = context;
            }
            ResolvedClasses classes = resolveClasses(appContext.getClassLoader());
            if (classes == null) {
                return;
            }
            Object def = buildAccessPointDef(appContext, classes, listening);
            if (def == null) {
                return;
            }
            int holderId = resolveMenuHolderId(appContext, classes.defClass);
            classes.notifyUpdate.invoke(null, def, Boolean.TRUE, new int[]{0, holderId});
        } catch (Throwable t) {
            Log.e(TAG, "syncAccessPoint failed", t);
        }
    }

    private static Object buildAccessPointDef(
            final Context appContext,
            ResolvedClasses classes,
            boolean listening) throws Exception {
        Object builder = classes.builderFactory.invoke(null);
        classes.setId.invoke(builder, ACCESS_POINT_ID);
        for (Field stringField : classes.builderStringFields) {
            if (!ACCESS_POINT_ID.equals(stringField.get(builder))) {
                stringField.set(builder, LABEL_SHORT);
                break;
            }
        }
        if (classes.builderIconField != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            classes.builderIconField.set(builder, getOrCreateIcon());
        }
        classes.setExtra.invoke(builder, "highlighted", Boolean.valueOf(listening));
        classes.setExtra.invoke(builder, "not_close_more_access_points", Boolean.FALSE);
        try {
            Class<?> pwuClass = Class.forName("pwu", false, appContext.getClassLoader());
            Object[] constants = pwuClass.getEnumConstants();
            if (constants != null && constants.length > 0) {
                classes.setExtra.invoke(builder, "widget_modes",
                        new HashSet<Object>(Arrays.asList(constants)));
            }
        } catch (Throwable ignored) {
        }
        classes.setOnClick.invoke(builder, new Runnable() {
            @Override
            public void run() {
                ReikoVoiceRouter.toggleGovorunDictation(appContext);
            }
        });
        return classes.build.invoke(builder);
    }

    private static int resolveMenuHolderId(Context context, Class<?> defClass) {
        try {
            int resolved = context.getResources().getIdentifier(
                    "access_points_menu", "id", context.getPackageName());
            if (resolved != 0) {
                return resolved;
            }
        } catch (Throwable ignored) {
        }
        return "mvd".equals(defClass.getName()) ? MENU_HOLDER_ID_1883 : DEFAULT_MENU_HOLDER_ID_18610;
    }

    private static ResolvedClasses resolveClasses(ClassLoader classLoader) {
        if (cachedClasses != null) {
            return cachedClasses;
        }
        if (resolutionAttempted || classLoader == null) {
            return null;
        }
        resolutionAttempted = true;
        for (String[] target : ACCESS_POINT_TARGETS) {
            try {
                Class<?> defClass = Class.forName(target[0], false, classLoader);
                Class<?> builderClass = Class.forName(target[1], false, classLoader);
                Class<?> notifyClass = Class.forName(target[2], false, classLoader);

                Method builderFactory = findNoArgStaticMethod(defClass, builderClass);
                Method build = findNoArgMethod(builderClass, defClass);
                Method setId = findMethod(builderClass, String.class);
                Method setExtra = findMethod(builderClass, String.class, Object.class);
                Method setOnClick = findMethod(builderClass, Runnable.class);
                Method notifyUpdate = findStaticNotifyMethod(notifyClass, defClass);

                if (builderFactory == null || build == null || setId == null
                        || setExtra == null || setOnClick == null || notifyUpdate == null) {
                    continue;
                }

                Field iconField = null;
                java.util.ArrayList<Field> stringFields = new java.util.ArrayList<Field>();
                for (Field f : builderClass.getDeclaredFields()) {
                    f.setAccessible(true);
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && f.getType() == Icon.class) {
                        iconField = f;
                    } else if (f.getType() == String.class) {
                        stringFields.add(f);
                    }
                }
                cachedClasses = new ResolvedClasses(
                        defClass,
                        builderFactory,
                        setId,
                        setExtra,
                        setOnClick,
                        build,
                        notifyUpdate,
                        iconField,
                        stringFields.toArray(new Field[0]));
                return cachedClasses;
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    private static Method findNoArgStaticMethod(Class<?> owner, Class<?> returnType) {
        for (Method m : owner.getDeclaredMethods()) {
            if (java.lang.reflect.Modifier.isStatic(m.getModifiers())
                    && m.getParameterTypes().length == 0
                    && m.getReturnType() == returnType) {
                m.setAccessible(true);
                return m;
            }
        }
        return null;
    }

    private static Method findNoArgMethod(Class<?> owner, Class<?> returnType) {
        for (Method m : owner.getDeclaredMethods()) {
            if (!java.lang.reflect.Modifier.isStatic(m.getModifiers())
                    && m.getParameterTypes().length == 0
                    && m.getReturnType() == returnType) {
                m.setAccessible(true);
                return m;
            }
        }
        return null;
    }

    private static Method findMethod(Class<?> owner, Class<?>... params) {
        for (Method m : owner.getDeclaredMethods()) {
            if (Arrays.equals(m.getParameterTypes(), params)) {
                m.setAccessible(true);
                return m;
            }
        }
        return null;
    }

    private static Method findStaticNotifyMethod(Class<?> notifyClass, Class<?> defClass) {
        for (Method m : notifyClass.getDeclaredMethods()) {
            Class<?>[] p = m.getParameterTypes();
            if (java.lang.reflect.Modifier.isStatic(m.getModifiers())
                    && p.length == 3
                    && p[0] == defClass
                    && (p[1] == boolean.class || p[1] == Boolean.class)
                    && p[2] == int[].class) {
                m.setAccessible(true);
                return m;
            }
        }
        return null;
    }

    private static Icon getOrCreateIcon() {
        if (cachedIcon != null) {
            return cachedIcon;
        }
        Bitmap bmp = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(Color.WHITE);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(7f);
        p.setStrokeCap(Paint.Cap.ROUND);
        // Simple offline microphone capsule + stand
        c.drawRoundRect(new RectF(34f, 16f, 62f, 54f), 14f, 14f, p);
        c.drawArc(new RectF(24f, 34f, 72f, 72f), 0f, 180f, false, p);
        c.drawLine(48f, 72f, 48f, 84f, p);
        c.drawLine(34f, 84f, 62f, 84f, p);
        cachedIcon = Icon.createWithBitmap(bmp);
        return cachedIcon;
    }
}
