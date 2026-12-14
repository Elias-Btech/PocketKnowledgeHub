package com.pocketknowledgehub.data.dao;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.Observer;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Utility that blocks until a LiveData emits its first value.
 *
 * Required because LiveData is asynchronous by default; with
 * InstantTaskExecutorRule the emission is synchronous, so the latch
 * typically unblocks immediately.
 */
public class LiveDataTestUtil {

    private LiveDataTestUtil() { }

    public static <T> T getOrAwaitValue(LiveData<T> liveData)
            throws InterruptedException, TimeoutException {
        final Object[] data    = new Object[1];
        final CountDownLatch latch = new CountDownLatch(1);

        Observer<T> observer = new Observer<T>() {
            @Override public void onChanged(T value) {
                data[0] = value;
                latch.countDown();
                liveData.removeObserver(this);
            }
        };
        liveData.observeForever(observer);

        if (!latch.await(2, TimeUnit.SECONDS)) {
            liveData.removeObserver(observer);
            throw new TimeoutException("LiveData never emitted a value.");
        }
        //noinspection unchecked
        return (T) data[0];
    }
}
