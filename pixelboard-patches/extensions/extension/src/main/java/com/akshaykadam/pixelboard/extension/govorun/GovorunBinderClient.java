package com.akshaykadam.pixelboard.extension.govorun;

import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.os.ParcelFileDescriptor;
import android.os.RemoteException;
import android.util.Log;

/**
 * Pure-Java Binder client for Govorun 2 Recognition API v1 (AIDL).
 * Matches com.govorun.api.v1.IRecognitionService & IContinuousRecognitionCallback.
 */
final class GovorunBinderClient {
    private static final String TAG = "PixelBoardGovorun";
    static final String SERVICE_ACTION = "com.govorun.api.RECOGNITION_SERVICE";
    static final String SERVICE_DESCRIPTOR = "com.govorun.api.v1.IRecognitionService";
    static final String CONTINUOUS_CB_DESCRIPTOR = "com.govorun.api.v1.IContinuousRecognitionCallback";

    static final int AUTH_REQUIRED = 0;
    static final int AUTH_GRANTED = 1;

    static final int SAMPLE_RATE_HZ = 16000;
    static final int CHANNEL_COUNT = 1;
    static final int BITS_PER_SAMPLE = 16;

    // Exact AIDL transaction codes from IRecognitionService.aidl (declaration order)
    private static final int TX_GET_PROTOCOL_VERSION = IBinder.FIRST_CALL_TRANSACTION;
    private static final int TX_GET_AUTH_STATUS = IBinder.FIRST_CALL_TRANSACTION + 1;
    private static final int TX_CREATE_AUTH_REQUEST = IBinder.FIRST_CALL_TRANSACTION + 2;
    private static final int TX_CANCEL = IBinder.FIRST_CALL_TRANSACTION + 4;
    private static final int TX_SUPPORTS_CONTINUOUS = IBinder.FIRST_CALL_TRANSACTION + 5;
    private static final int TX_RECOGNIZE_CONTINUOUS = IBinder.FIRST_CALL_TRANSACTION + 6;

    // Exact AIDL transaction codes from IContinuousRecognitionCallback.aidl
    private static final int CB_ON_READY = IBinder.FIRST_CALL_TRANSACTION;
    private static final int CB_ON_SPEECH_STATE = IBinder.FIRST_CALL_TRANSACTION + 1;
    private static final int CB_ON_FINAL_RESULT = IBinder.FIRST_CALL_TRANSACTION + 2;
    private static final int CB_ON_STOPPED = IBinder.FIRST_CALL_TRANSACTION + 3;
    private static final int CB_ON_ERROR = IBinder.FIRST_CALL_TRANSACTION + 4;

    interface BindListener {
        void onConnected(GovorunBinderClient client);
        void onFailed(String reason);
    }

    interface ContinuousListener {
        void onReady(String sessionId);
        void onSpeechStateChanged(String sessionId, boolean active);
        void onFinalResult(String sessionId, long sequence, String text);
        void onStopped(String sessionId);
        void onError(String sessionId, int code, String safeMessage);
    }

    private final Context appContext;
    private volatile IBinder remote;
    private volatile boolean bound;
    private ServiceConnection connection;

    GovorunBinderClient(Context context) {
        Context app = context.getApplicationContext();
        this.appContext = app != null ? app : context;
    }

    void bind(final BindListener listener) {
        if (remote != null && remote.isBinderAlive()) {
            listener.onConnected(this);
            return;
        }
        Intent intent = new Intent(SERVICE_ACTION);
        intent.setPackage(GboardGovorunSettings.GOVORUN_PACKAGE);
        connection = new ServiceConnection() {
            @Override
            public void onServiceConnected(ComponentName name, IBinder service) {
                remote = service;
                bound = true;
                listener.onConnected(GovorunBinderClient.this);
            }

            @Override
            public void onServiceDisconnected(ComponentName name) {
                remote = null;
                bound = false;
            }
        };
        try {
            boolean ok = appContext.bindService(intent, connection, Context.BIND_AUTO_CREATE);
            if (!ok) {
                unbind();
                listener.onFailed("Govorun service not available");
            }
        } catch (Throwable t) {
            Log.e(TAG, "bindService failed", t);
            unbind();
            listener.onFailed("Bind error: " + t.getMessage());
        }
    }

    void unbind() {
        remote = null;
        if (bound && connection != null) {
            try {
                appContext.unbindService(connection);
            } catch (Throwable ignored) {
            }
        }
        bound = false;
        connection = null;
    }

    int getProtocolVersion() throws RemoteException {
        IBinder binder = requireBinder();
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(SERVICE_DESCRIPTOR);
            binder.transact(TX_GET_PROTOCOL_VERSION, data, reply, 0);
            reply.readException();
            return reply.readInt();
        } finally {
            reply.recycle();
            data.recycle();
        }
    }

    int getAuthorizationStatus(String clientPackage) throws RemoteException {
        IBinder binder = requireBinder();
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(SERVICE_DESCRIPTOR);
            data.writeString(clientPackage);
            binder.transact(TX_GET_AUTH_STATUS, data, reply, 0);
            reply.readException();
            return reply.readInt();
        } finally {
            reply.recycle();
            data.recycle();
        }
    }

    PendingIntent createAuthorizationRequest(String clientPackage) throws RemoteException {
        IBinder binder = requireBinder();
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(SERVICE_DESCRIPTOR);
            data.writeString(clientPackage);
            binder.transact(TX_CREATE_AUTH_REQUEST, data, reply, 0);
            reply.readException();
            if (reply.readInt() != 0) {
                return PendingIntent.CREATOR.createFromParcel(reply);
            }
            return null;
        } finally {
            reply.recycle();
            data.recycle();
        }
    }

    boolean supportsContinuousRecognition() throws RemoteException {
        IBinder binder = requireBinder();
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(SERVICE_DESCRIPTOR);
            binder.transact(TX_SUPPORTS_CONTINUOUS, data, reply, 0);
            reply.readException();
            return reply.readInt() != 0;
        } finally {
            reply.recycle();
            data.recycle();
        }
    }

    void recognizeContinuous(
            String clientPackage,
            String sessionId,
            ParcelFileDescriptor pcmReadFd,
            final ContinuousListener listener) throws RemoteException {
        IBinder binder = requireBinder();
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        Binder callbackStub = new Binder() {
            @Override
            protected boolean onTransact(int code, Parcel in, Parcel out, int flags)
                    throws RemoteException {
                if (code == INTERFACE_TRANSACTION) {
                    out.writeString(CONTINUOUS_CB_DESCRIPTOR);
                    return true;
                }
                if (code >= CB_ON_READY && code <= CB_ON_ERROR) {
                    in.enforceInterface(CONTINUOUS_CB_DESCRIPTOR);
                    switch (code) {
                        case CB_ON_READY:
                            listener.onReady(in.readString());
                            return true;
                        case CB_ON_SPEECH_STATE:
                            listener.onSpeechStateChanged(in.readString(), in.readInt() != 0);
                            return true;
                        case CB_ON_FINAL_RESULT:
                            listener.onFinalResult(in.readString(), in.readLong(), in.readString());
                            return true;
                        case CB_ON_STOPPED:
                            listener.onStopped(in.readString());
                            return true;
                        case CB_ON_ERROR:
                            listener.onError(in.readString(), in.readInt(), in.readString());
                            return true;
                        default:
                            break;
                    }
                }
                return super.onTransact(code, in, out, flags);
            }
        };
        try {
            data.writeInterfaceToken(SERVICE_DESCRIPTOR);
            data.writeString(clientPackage);
            data.writeString(sessionId);
            if (pcmReadFd != null) {
                data.writeInt(1);
                pcmReadFd.writeToParcel(data, 0);
            } else {
                data.writeInt(0);
            }
            data.writeInt(SAMPLE_RATE_HZ);
            data.writeInt(CHANNEL_COUNT);
            data.writeInt(BITS_PER_SAMPLE);
            data.writeStrongBinder(callbackStub);
            binder.transact(TX_RECOGNIZE_CONTINUOUS, data, reply, 0);
            reply.readException();
        } finally {
            reply.recycle();
            data.recycle();
        }
    }

    void cancel(String clientPackage, String sessionId) {
        IBinder binder = remote;
        if (binder == null || !binder.isBinderAlive()) {
            return;
        }
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(SERVICE_DESCRIPTOR);
            data.writeString(clientPackage);
            data.writeString(sessionId);
            binder.transact(TX_CANCEL, data, reply, 0);
            reply.readException();
        } catch (Throwable ignored) {
        } finally {
            reply.recycle();
            data.recycle();
        }
    }

    private IBinder requireBinder() throws RemoteException {
        IBinder binder = remote;
        if (binder == null || !binder.isBinderAlive()) {
            throw new RemoteException("Govorun binder is not connected");
        }
        return binder;
    }
}
