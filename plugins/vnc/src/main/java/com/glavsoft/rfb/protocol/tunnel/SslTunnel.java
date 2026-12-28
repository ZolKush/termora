// Copyright (C) 2010 - 2014 GlavSoft LLC.
// All rights reserved.
//
// -----------------------------------------------------------------------
// This file is part of the TightVNC software.  Please visit our Web site:
//
//                       http://www.tightvnc.com/
//
// This program is free software; you can redistribute it and/or modify
// it under the terms of the GNU General Public License as published by
// the Free Software Foundation; either version 2 of the License, or
// (at your option) any later version.
//
// This program is distributed in the hope that it will be useful,
// but WITHOUT ANY WARRANTY; without even the implied warranty of
// MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
// GNU General Public License for more details.
//
// You should have received a copy of the GNU General Public License along
// with this program; if not, write to the Free Software Foundation, Inc.,
// 51 Franklin Street, Fifth Floor, Boston, MA 02110-1301 USA.
// -----------------------------------------------------------------------
//
package com.glavsoft.rfb.protocol.tunnel;

import com.glavsoft.exceptions.TransportException;
import com.glavsoft.transport.Transport;

import java.net.InetSocketAddress;
import javax.net.ssl.*;

public class SslTunnel implements TunnelHandler {
    @Override public int getId() { return TunnelType.SSL.code; }

    @Override
    public Transport createTunnel(Transport transport) throws TransportException {
        var socket = transport.getSocket();
        if (socket == null) throw new TransportException("TLS requires a connected socket");
        try {
            var address = (InetSocketAddress) socket.getRemoteSocketAddress();
            var factory = SSLContext.getDefault().getSocketFactory();
            var tls = (SSLSocket) factory.createSocket(socket, address.getHostString(), address.getPort(), true);
            var parameters = tls.getSSLParameters();
            parameters.setProtocols(new String[]{"TLSv1.3", "TLSv1.2"});
            parameters.setEndpointIdentificationAlgorithm("HTTPS");
            tls.setSSLParameters(parameters);
            tls.startHandshake();
            return new Transport(tls);
        } catch (Exception e) {
            throw new TransportException("Could not establish verified TLS connection", e);
        }
    }

    public static boolean isTransportAvailable() { return true; }
}
