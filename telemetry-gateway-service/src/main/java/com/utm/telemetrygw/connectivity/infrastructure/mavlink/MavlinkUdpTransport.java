package com.utm.telemetrygw.connectivity.infrastructure.mavlink;

import io.dronefleet.mavlink.MavlinkConnection;
import io.dronefleet.mavlink.MavlinkMessage;
import lombok.extern.slf4j.Slf4j;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.SocketAddress;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantLock;

@Slf4j
public class MavlinkUdpTransport {

    private static final int UDP_BUFFER_SIZE = 4096;

    @FunctionalInterface
    public interface DatagramMessageConsumer {
        void onMessage(MavlinkMessage<?> message, SocketAddress senderAddress);
    }

    @FunctionalInterface
    public interface DatagramBatchCallback {
        void onDatagramProcessed();
    }

    private final MavlinkProperties properties;
    private final ByteArrayOutputStream outboundBuffer = new ByteArrayOutputStream(512);
    private final MavlinkConnection outboundConnection =
            MavlinkConnection.create(InputStream.nullInputStream(), outboundBuffer);
    private final ReentrantLock outboundLock = new ReentrantLock();
    private final ReentrantLock lifecycleLock = new ReentrantLock();
    private final AtomicLong rxParserCreationCount = new AtomicLong();
    private final AtomicBoolean running = new AtomicBoolean(false);

    private volatile DatagramSocket socket;
    private volatile Thread receiverThread;

    public MavlinkUdpTransport(MavlinkProperties properties) {
        this.properties = properties != null ? properties : new MavlinkProperties();
    }

    public boolean startOnPort(int port, DatagramMessageConsumer messageConsumer, DatagramBatchCallback afterDatagram) {
        lifecycleLock.lock();
        try {
            if (running.get()) {
                return true;
            }
            DatagramSocket boundSocket = null;
            try {
                boundSocket = new DatagramSocket(port);
                boundSocket.setSoTimeout(1000);
                this.socket = boundSocket;
                this.running.set(true);
                DatagramSocket activeSocket = boundSocket;
                this.receiverThread = Thread.ofVirtual()
                        .name("mavlink-udp-rx")
                        .start(() -> receiveLoop(activeSocket, messageConsumer, afterDatagram));
                log.info("MAVLink v2 UDP adapter listening on port {} (GCS sysId={}, compId={})",
                        boundSocket.getLocalPort(), properties.getGcsSystemId(), properties.getGcsComponentId());
                return true;
            } catch (SocketException ex) {
                if (boundSocket != null && !boundSocket.isClosed()) {
                    boundSocket.close();
                }
                log.error("Failed to bind MAVLink UDP port {}: {}", port, ex.getMessage());
                return false;
            }
        } finally {
            lifecycleLock.unlock();
        }
    }

    public void shutdown() {
        lifecycleLock.lock();
        try {
            running.set(false);
            DatagramSocket activeSocket = this.socket;
            this.socket = null;
            if (activeSocket != null && !activeSocket.isClosed()) {
                activeSocket.close();
            }
            Thread rx = this.receiverThread;
            this.receiverThread = null;
            if (rx != null) {
                rx.interrupt();
            }
        } finally {
            lifecycleLock.unlock();
        }
    }

    public boolean isRunning() {
        return running.get();
    }

    public boolean isOpen() {
        DatagramSocket activeSocket = this.socket;
        return activeSocket != null && !activeSocket.isClosed();
    }

    public int getBoundPort() {
        DatagramSocket activeSocket = this.socket;
        return activeSocket != null ? activeSocket.getLocalPort() : -1;
    }

    public long getRxParserCreationCount() {
        return rxParserCreationCount.get();
    }

    public void sendMavlink2(SocketAddress target, Object payload) throws IOException {
        DatagramSocket activeSocket = this.socket;
        if (activeSocket == null || activeSocket.isClosed() || target == null) {
            throw new IOException("MAVLink UDP socket is not open");
        }
        byte[] frame = serializeMavlink2(payload);
        activeSocket.send(new DatagramPacket(frame, frame.length, target));
    }

    public void sendRawFrame(SocketAddress target, byte[] frame) throws IOException {
        DatagramSocket activeSocket = this.socket;
        if (activeSocket == null || activeSocket.isClosed() || target == null || frame == null) {
            return;
        }
        activeSocket.send(new DatagramPacket(frame, frame.length, target));
    }

    public byte[] serializeMavlink2(Object payload) throws IOException {
        outboundLock.lock();
        try {
            outboundBuffer.reset();
            outboundConnection.send2(properties.getGcsSystemId(), properties.getGcsComponentId(), payload);
            return outboundBuffer.toByteArray();
        } finally {
            outboundLock.unlock();
        }
    }

    private void receiveLoop(
            DatagramSocket activeSocket,
            DatagramMessageConsumer messageConsumer,
            DatagramBatchCallback afterDatagram) {
        byte[] buffer = new byte[UDP_BUFFER_SIZE];
        DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
        ResettableByteArrayInputStream rxStream = new ResettableByteArrayInputStream();
        MavlinkConnection rxConn = createRxConnection(rxStream);
        while (running.get() && !activeSocket.isClosed()) {
            try {
                packet.setLength(buffer.length);
                activeSocket.receive(packet);
                rxConn = handleDatagram(
                        rxConn, rxStream, packet.getData(), packet.getLength(),
                        packet.getSocketAddress(), messageConsumer, afterDatagram);
            } catch (SocketTimeoutException ignored) {
            } catch (SocketException ex) {
                if (running.get()) {
                    log.warn("MAVLink UDP socket error: {}", ex.getMessage());
                }
                break;
            } catch (Exception ex) {
                log.warn("Unexpected error processing MAVLink datagram: {}", ex.getMessage());
            }
        }
    }

    private MavlinkConnection createRxConnection(ResettableByteArrayInputStream rxStream) {
        rxParserCreationCount.incrementAndGet();
        return MavlinkConnection.create(rxStream, OutputStream.nullOutputStream());
    }

    private MavlinkConnection handleDatagram(
            MavlinkConnection rxConn,
            ResettableByteArrayInputStream rxStream,
            byte[] data,
            int length,
            SocketAddress senderAddress,
            DatagramMessageConsumer messageConsumer,
            DatagramBatchCallback afterDatagram) {
        if (length <= 0) {
            return rxConn;
        }
        rxStream.reset(data, length);
        MavlinkConnection activeConn = rxConn;
        while (true) {
            try {
                MavlinkMessage<?> msg = activeConn.next();
                if (msg == null) {
                    break;
                }
                messageConsumer.onMessage(msg, senderAddress);
            } catch (EOFException eof) {
                break;
            } catch (IOException ex) {
                log.debug("Malformed MAVLink packet from {}: {}", senderAddress, ex.getMessage());
                activeConn = createRxConnection(rxStream);
                break;
            }
        }
        if (afterDatagram != null) {
            afterDatagram.onDatagramProcessed();
        }
        return activeConn;
    }

    private static final class ResettableByteArrayInputStream extends InputStream {
        private byte[] buf = new byte[0];
        private int pos;
        private int count;

        void reset(byte[] data, int length) {
            this.buf = data;
            this.pos = 0;
            this.count = Math.max(0, Math.min(length, data.length));
        }

        @Override
        public int read() {
            return pos < count ? (buf[pos++] & 0xFF) : -1;
        }

        @Override
        public int read(byte[] b, int off, int len) {
            if (pos >= count) {
                return -1;
            }
            int avail = count - pos;
            int toCopy = Math.min(len, avail);
            System.arraycopy(buf, pos, b, off, toCopy);
            pos += toCopy;
            return toCopy;
        }

        @Override
        public int available() {
            return Math.max(0, count - pos);
        }
    }
}
