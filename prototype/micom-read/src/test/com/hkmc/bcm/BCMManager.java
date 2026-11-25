package com.hkmc.bcm;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

public class BCMManager {
    public BCMPowerListener listener;
    public int adds;
    public int removes;
    public boolean failAdd;
    public boolean failRemove;
    public Boolean initial;
    public boolean crossThreadCallback;
    public boolean crossThreadRemoveCallback;
    public CountDownLatch addEntered;
    public CountDownLatch continueAdd;
    public void addPowerListener(BCMPowerListener value) {
        adds++;
        listener = value;
        if (addEntered != null) {
            addEntered.countDown();
            try {
                if (!continueAdd.await(2, TimeUnit.SECONDS)) throw new IllegalStateException("add timed out");
            } catch (InterruptedException e) { throw new IllegalStateException(e); }
        }
        if (crossThreadCallback) {
            final BCMPowerListener target = value;
            Thread thread = new Thread(new Runnable() {
                public void run() { target.onIgnitionChanged(true); }
            });
            thread.setDaemon(true);
            thread.start();
            try { thread.join(500); }
            catch (InterruptedException e) { throw new IllegalStateException(e); }
            if (thread.isAlive()) throw new IllegalStateException("callback blocked during add");
        }
        if (initial != null) value.onIgnitionChanged(initial.booleanValue());
        if (failAdd) throw new IllegalStateException("add failed");
    }
    public void removePowerListener(BCMPowerListener value) {
        removes++;
        if (crossThreadRemoveCallback) {
            final BCMPowerListener target = value;
            Thread thread = new Thread(new Runnable() {
                public void run() { target.onIgnitionChanged(false); }
            });
            thread.setDaemon(true);
            thread.start();
            try { thread.join(500); }
            catch (InterruptedException e) { throw new IllegalStateException(e); }
            if (thread.isAlive()) throw new IllegalStateException("callback blocked during remove");
        }
        if (failRemove) throw new IllegalStateException("remove failed");
        if (listener == value) listener = null;
    }
}
