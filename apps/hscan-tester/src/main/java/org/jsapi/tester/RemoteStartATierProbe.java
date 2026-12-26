package org.jsapi.tester;

import android.os.Binder;
import android.os.DeadObjectException;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Binder probe for the A-grade reads and B-grade listener register/unregister pairs in
 * {@link RemoteStartATierWhitelist}. Every call here runs on a private worker thread
 * with a fixed timeout, per the field plan's section 2.1 thread rule; it is never
 * invoked directly from the UI thread.
 *
 * This class is only ever driven by a {@link RemoteStartATierItem} drawn from
 * {@link RemoteStartATierWhitelist}'s fixed lists. It must never accept a
 * caller-supplied transaction number or enumerate one.
 */
final class RemoteStartATierProbe {
    static final long CALL_TIMEOUT_MS = 3000L;
    static final long CALLBACK_WAIT_MS = 10000L;

    private final ExecutorService worker = Executors.newSingleThreadExecutor();

    void shutdown() {
        worker.shutdownNow();
    }

    /** The result of resolving one service: its binder (if found and descriptor-matched) and the descriptor-check result to report either way. */
    static final class ResolvedService {
        final IBinder binder;
        final RemoteStartATierResult descriptorResult;

        ResolvedService(IBinder binder, RemoteStartATierResult descriptorResult) {
            this.binder = binder;
            this.descriptorResult = descriptorResult;
        }
    }

    /**
     * A callback sink for B-grade listener registration. When {@code decodeBcm} is set
     * (the BCM listener), each arriving callback is matched against the fixed
     * {@link RemoteStartATierCallbackMap} and labelled with its AIDL method name and
     * decoded int/boolean arguments -- this is how the 9 void-returning BCM getters have
     * their value delivered (the getter returns void; the real value arrives on the
     * matching IBCMListener callback). For the TMU and Power listeners, which have no
     * decode table here, it falls back to the raw transaction code plus a leading int.
     *
     * Decoding only parses ints already present in a callback parcel the service sent;
     * it never issues a transaction and never rejects a callback. A parse failure or an
     * unknown code simply degrades to the raw-code label.
     */
    static final class CallbackSink extends Binder {
        private final List<RemoteStartATierResult> received =
                java.util.Collections.synchronizedList(new ArrayList<RemoteStartATierResult>());
        private final String serviceName;
        private final boolean decodeBcm;

        CallbackSink(String serviceName) {
            this(serviceName, false);
        }

        CallbackSink(String serviceName, boolean decodeBcm) {
            this.serviceName = serviceName;
            this.decodeBcm = decodeBcm;
        }

        List<RemoteStartATierResult> drain() {
            synchronized (received) {
                List<RemoteStartATierResult> copy = new ArrayList<RemoteStartATierResult>(received);
                received.clear();
                return copy;
            }
        }

        @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags)
                throws RemoteException {
            if (code == IBinder.INTERFACE_TRANSACTION || code == IBinder.DUMP_TRANSACTION
                    || code == IBinder.PING_TRANSACTION) {
                return super.onTransact(code, data, reply, flags);
            }
            RemoteStartATierCallbackMap.Callback known =
                    decodeBcm ? RemoteStartATierCallbackMap.bcmCallback(code) : null;
            if (known != null) {
                received.add(decodeKnown(code, known, data));
            } else {
                received.add(decodeGeneric(code, data));
            }
            if (reply != null) reply.writeNoException();
            return true;
        }

        private RemoteStartATierResult decodeKnown(int code, RemoteStartATierCallbackMap.Callback cb,
                Parcel data) {
            StringBuilder values = new StringBuilder();
            values.append('[');
            try {
                data.readString(); // listener interface token; not validated here
                for (int i = 0; i < cb.args.length; i++) {
                    if (i > 0) values.append(',');
                    if (data.dataAvail() < 4) {
                        values.append('?');
                        continue;
                    }
                    int raw = data.readInt();
                    if (cb.args[i] == RemoteStartATierCallbackMap.ArgKind.BOOL) {
                        values.append(raw != 0 ? "true" : "false");
                    } else {
                        values.append(raw);
                    }
                }
            } catch (RuntimeException ignored) {
                // best-effort decode only; a parse failure never rejects the callback
            }
            values.append(']');
            return RemoteStartATierResult.callbackDecoded(serviceName,
                    cb.method + "(txn=" + code + ")", code, values.toString());
        }

        private RemoteStartATierResult decodeGeneric(int code, Parcel data) {
            Integer firstInt = null;
            try {
                data.readString(); // the proxy's interface token for the listener descriptor; not validated here
                if (data.dataAvail() >= 4) firstInt = Integer.valueOf(data.readInt());
            } catch (RuntimeException ignored) {
                // best-effort decode only; a parse failure never rejects the callback
            }
            return RemoteStartATierResult.callbackReceived(serviceName,
                    firstInt == null ? ("callback_txn_" + code) : ("callback_txn_" + code + "_first_int_" + firstInt));
        }
    }

    /** Looks up one MICOM service by its fixed binder name. Never lists or enumerates services. */
    private IBinder getService(String serviceName) {
        try {
            Class<?> serviceManager = Class.forName("android.os.ServiceManager");
            Method getService = serviceManager.getMethod("getService", String.class);
            Object result = getService.invoke(null, serviceName);
            return (IBinder) result;
        } catch (Exception reflectionFailure) {
            return null;
        }
    }

    /** Resolves a service and checks its descriptor; does not call any A/B method yet. */
    ResolvedService resolve(final RemoteStartATierService service) {
        final IBinder binder = getService(service.binderName);
        if (binder == null) {
            return new ResolvedService(null, RemoteStartATierResult.serviceNotFound(service.binderName));
        }
        try {
            String descriptor = runWithTimeout(new Callable<String>() {
                public String call() throws RemoteException {
                    return binder.getInterfaceDescriptor();
                }
            });
            if (!service.descriptor.equals(descriptor)) {
                return new ResolvedService(null,
                        RemoteStartATierResult.descriptorMismatch(service.binderName, descriptor));
            }
            return new ResolvedService(binder, RemoteStartATierResult.descriptorOk(service.binderName, descriptor));
        } catch (TimeoutException timeout) {
            return new ResolvedService(null,
                    RemoteStartATierResult.callTimeout(service.binderName, "getInterfaceDescriptor", -1));
        } catch (RuntimeException failure) {
            return new ResolvedService(null, RemoteStartATierResult.appException(
                    service.binderName, "getInterfaceDescriptor", -1, failure.getClass().getName()));
        } catch (RemoteException failure) {
            return new ResolvedService(null, RemoteStartATierResult.remoteExceptionDeadObject(
                    service.binderName, "getInterfaceDescriptor", -1, failure.getClass().getName()));
        }
    }

    /** Calls one A-grade read item and classifies the outcome. */
    RemoteStartATierResult probeRead(final IBinder binder, final RemoteStartATierItem item) {
        try {
            Object value = runWithTimeout(new Callable<Object>() {
                public Object call() throws RemoteException {
                    return transactRead(binder, item);
                }
            });
            return RemoteStartATierResult.ok(item.service.binderName, item.methodName, item.txn, value);
        } catch (TimeoutException timeout) {
            return RemoteStartATierResult.callTimeout(item.service.binderName, item.methodName, item.txn);
        } catch (SecurityException security) {
            return RemoteStartATierResult.securityException(item.service.binderName, item.methodName, item.txn,
                    security.getClass().getName());
        } catch (DeadObjectException dead) {
            return RemoteStartATierResult.remoteExceptionDeadObject(item.service.binderName, item.methodName,
                    item.txn, dead.getClass().getName());
        } catch (RemoteException remote) {
            return RemoteStartATierResult.remoteExceptionDeadObject(item.service.binderName, item.methodName,
                    item.txn, remote.getClass().getName());
        } catch (RuntimeException other) {
            return RemoteStartATierResult.appException(item.service.binderName, item.methodName, item.txn,
                    other.getClass().getName());
        }
    }

    /** Calls one B-grade register/unregister item and classifies the outcome. */
    RemoteStartATierResult registerListener(final IBinder binder, final RemoteStartATierService service,
            final int txn, final String methodName, final CallbackSink sink) {
        try {
            runWithTimeout(new Callable<Object>() {
                public Object call() throws RemoteException {
                    transactRegister(binder, service, txn, sink);
                    return null;
                }
            });
            return RemoteStartATierResult.ok(service.binderName, methodName, txn, null);
        } catch (TimeoutException timeout) {
            return RemoteStartATierResult.callTimeout(service.binderName, methodName, txn);
        } catch (SecurityException security) {
            return RemoteStartATierResult.securityException(service.binderName, methodName, txn,
                    security.getClass().getName());
        } catch (DeadObjectException dead) {
            return RemoteStartATierResult.remoteExceptionDeadObject(service.binderName, methodName, txn,
                    dead.getClass().getName());
        } catch (RemoteException remote) {
            return RemoteStartATierResult.remoteExceptionDeadObject(service.binderName, methodName, txn,
                    remote.getClass().getName());
        } catch (RuntimeException other) {
            return RemoteStartATierResult.appException(service.binderName, methodName, txn,
                    other.getClass().getName());
        }
    }

    private static Object transactRead(IBinder binder, RemoteStartATierItem item) throws RemoteException {
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(item.service.descriptor);
            boolean delivered = binder.transact(item.txn, data, reply, 0);
            if (!delivered) throw new RemoteException("transaction not handled: txn=" + item.txn);
            reply.readException();
            switch (item.returnKind) {
                case BOOLEAN: return Boolean.valueOf(reply.readInt() != 0);
                case INT: return Integer.valueOf(reply.readInt());
                case BYTE: return Byte.valueOf(reply.readByte());
                case FLOAT: return Float.valueOf(reply.readFloat());
                default: return null;
            }
        } finally {
            reply.recycle();
            data.recycle();
        }
    }

    /**
     * Writes the register/unregister call. BCM and TMU take (Listener, IBinder); this
     * probe passes the same callback stub for both, matching the common HKMC
     * death-token convention seen elsewhere in this report. The field plan does not
     * pin the exact second-argument convention down; if it is wrong, the registration
     * call fails safely and that failure is recorded -- nothing beyond the
     * registration attempt reaches the vehicle. Power's register/unregister take a
     * single listener argument only.
     */
    private static void transactRegister(IBinder binder, RemoteStartATierService service, int txn,
            CallbackSink sink) throws RemoteException {
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(service.descriptor);
            data.writeStrongBinder(sink);
            if (service != RemoteStartATierService.POWER) {
                data.writeStrongBinder(sink);
            }
            boolean delivered = binder.transact(txn, data, reply, 0);
            if (!delivered) throw new RemoteException("transaction not handled: txn=" + txn);
            reply.readException();
        } finally {
            reply.recycle();
            data.recycle();
        }
    }

    private <T> T runWithTimeout(Callable<T> task) throws TimeoutException, RemoteException {
        Future<T> future = worker.submit(task);
        try {
            return future.get(CALL_TIMEOUT_MS, TimeUnit.MILLISECONDS);
        } catch (TimeoutException timeout) {
            future.cancel(true);
            throw timeout;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new RuntimeException(interrupted);
        } catch (ExecutionException wrapped) {
            Throwable cause = wrapped.getCause();
            if (cause instanceof RemoteException) throw (RemoteException) cause;
            if (cause instanceof RuntimeException) throw (RuntimeException) cause;
            if (cause instanceof Error) throw (Error) cause;
            throw new RuntimeException(cause);
        }
    }
}
