package onnx;

import ai.onnxruntime.*;
import java.nio.FloatBuffer;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

final class Onnx {

    static final class Failed extends Exception { Failed(OrtException e) { super(e.getMessage()); } }

    private static final Map<Long, Object> OBJECTS = new ConcurrentHashMap<>();
    private static final AtomicLong NEXT = new AtomicLong();

    private static long keep(Object object) { long handle = NEXT.incrementAndGet(); OBJECTS.put(handle, object); return handle; }
    @SuppressWarnings("unchecked") private static <T> T get(long handle) { return (T) Objects.requireNonNull(OBJECTS.get(handle), "this handle is closed"); }

    static long load(String path) throws Failed {
        try { return keep(OrtEnvironment.getEnvironment().createSession(path)); } catch (OrtException e) { throw new Failed(e); }
    }
    static long new_tensor(long rows, long columns) { return keep(new Tensor(FloatBuffer.allocate((int) (rows * columns)), new long[] {rows, columns})); }
    static void set(long tensor, long index, double value) { Onnx.<Tensor>get(tensor).values.put((int) index, (float) value); }
    static double value_at(long tensor, long index) { return Onnx.<Tensor>get(tensor).values.get((int) index); }
    static long size(long tensor) { return Onnx.<Tensor>get(tensor).values.capacity(); }
    static long calculate(long model, long tensor) throws Failed {
        OrtSession session = get(model); Tensor input = get(tensor);
        try (OnnxTensor given = OnnxTensor.createTensor(OrtEnvironment.getEnvironment(), input.values.duplicate().rewind(), input.shape);
             OrtSession.Result result = session.run(Map.of(session.getInputNames().iterator().next(), given))) {
            OnnxTensor first = (OnnxTensor) result.get(0);
            return keep(new Tensor(first.getFloatBuffer(), first.getInfo().getShape()));
        } catch (OrtException e) { throw new Failed(e); }
    }
    static void close(long handle) {
        if (OBJECTS.remove(handle) instanceof OrtSession session) { try { session.close(); } catch (OrtException e) { /* nothing to do */ } }
    }
    private record Tensor(FloatBuffer values, long[] shape) {}
}
