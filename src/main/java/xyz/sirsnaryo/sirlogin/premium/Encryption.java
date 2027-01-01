package xyz.sirsnaryo.sirlogin.premium;

import io.netty.buffer.ByteBuf;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.security.GeneralSecurityException;

final class Encryption {
    private Encryption() {
    }

    static void install(Channel channel, byte[] secret) throws GeneralSecurityException {
        install(channel, secret, secret, secret, secret);
    }

    /** 26.4 uses a separate key and IV for each direction. */
    static void install(Channel channel, byte[] readKey, byte[] readIv, byte[] writeKey, byte[] writeIv)
            throws GeneralSecurityException {
        Cipher decrypt = cipher(Cipher.DECRYPT_MODE, readKey, readIv);
        Cipher encrypt = cipher(Cipher.ENCRYPT_MODE, writeKey, writeIv);
        channel.pipeline().addBefore("splitter", "sirlogin-decrypt", new ChannelInboundHandlerAdapter() {
            @Override
            public void channelRead(ChannelHandlerContext context, Object message) {
                context.fireChannelRead(message instanceof ByteBuf buffer ? apply(decrypt, context, buffer) : message);
            }
        });
        channel.pipeline().addBefore("prepender", "sirlogin-encrypt", new ChannelOutboundHandlerAdapter() {
            @Override
            public void write(ChannelHandlerContext context, Object message, ChannelPromise promise) {
                context.write(message instanceof ByteBuf buffer ? apply(encrypt, context, buffer) : message, promise);
            }
        });
    }

    private static Cipher cipher(int mode, byte[] secret, byte[] iv) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("AES/CFB8/NoPadding");
        cipher.init(mode, new SecretKeySpec(secret, "AES"), new IvParameterSpec(iv));
        return cipher;
    }

    private static ByteBuf apply(Cipher cipher, ChannelHandlerContext context, ByteBuf input) {
        try {
            byte[] bytes = new byte[input.readableBytes()];
            input.readBytes(bytes);
            byte[] result = cipher.update(bytes);
            ByteBuf output = context.alloc().buffer(bytes.length);
            if (result != null) output.writeBytes(result);
            return output;
        } finally {
            input.release();
        }
    }
}
