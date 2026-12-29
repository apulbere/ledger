package ledger.webdemo;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.net.InetAddress;
import java.net.Socket;
import java.net.SocketAddress;
import java.nio.charset.StandardCharsets;
import javax.net.SocketFactory;
import org.graalvm.webimage.api.JS;
import sun.misc.Unsafe;

/** Sockets for pgjdbc that end in PGlite: what the driver wrote is answered when it next reads. */
public final class PgliteSocketFactory extends SocketFactory {

    /** Postgres wire protocol, one char per byte: Web Image has no byte array conversion. */
    @JS.Coerce
    @JS("return globalThis.pgliteWire(messages);")
    private static native String exchange(String messages);

    @Override
    public Socket createSocket() {
        // Web Image deletes java.net.Socket, constructors included, so this subclass is created without running them.
        try {
            Field unsafe = Unsafe.class.getDeclaredField("theUnsafe");
            unsafe.setAccessible(true);
            PgliteSocket socket = (PgliteSocket) ((Unsafe) unsafe.get(null)).allocateInstance(PgliteSocket.class);
            socket.open();
            return socket;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public Socket createSocket(String host, int port) {
        throw new UnsupportedOperationException();
    }

    @Override
    public Socket createSocket(String host, int port, InetAddress localHost, int localPort) {
        throw new UnsupportedOperationException();
    }

    @Override
    public Socket createSocket(InetAddress host, int port) {
        throw new UnsupportedOperationException();
    }

    @Override
    public Socket createSocket(InetAddress address, int port, InetAddress localAddress, int localPort) {
        throw new UnsupportedOperationException();
    }

    /** Overrides every method pgjdbc calls. */
    private static final class PgliteSocket extends Socket {

        private ByteArrayOutputStream written;
        private byte[] answer;
        private int position;
        private boolean closed;

        void open() {
            written = new ByteArrayOutputStream();
            answer = new byte[0];
        }

        private int available() {
            if (position == answer.length && written.size() > 0) {
                answer = exchange(written.toString(StandardCharsets.ISO_8859_1)).getBytes(StandardCharsets.ISO_8859_1);
                position = 0;
                written.reset();
            }
            return answer.length - position;
        }

        @Override
        public InputStream getInputStream() {
            return new InputStream() {
                @Override
                public int read() {
                    return PgliteSocket.this.available() == 0 ? -1 : answer[position++] & 0xFF;
                }

                @Override
                public int read(byte[] target, int offset, int length) {
                    int count = Math.min(length, PgliteSocket.this.available());
                    if (count == 0) {
                        return length == 0 ? 0 : -1;
                    }
                    System.arraycopy(answer, position, target, offset, count);
                    position += count;
                    return count;
                }

                @Override
                public int available() {
                    return PgliteSocket.this.available();
                }
            };
        }

        @Override
        public OutputStream getOutputStream() {
            return written;
        }

        @Override
        public void connect(SocketAddress endpoint, int timeout) {
        }

        @Override
        public boolean isConnected() {
            return true;
        }

        @Override
        public boolean isClosed() {
            return closed;
        }

        @Override
        public void close() {
            closed = true;
        }

        @Override
        public void setTcpNoDelay(boolean on) {
        }

        @Override
        public void setKeepAlive(boolean on) {
        }

        @Override
        public void setSoTimeout(int timeout) {
        }

        @Override
        public int getSoTimeout() {
            return 0;
        }

        @Override
        public int getSendBufferSize() {
            return 8192;
        }
    }
}
