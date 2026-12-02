package com.source.open.service;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.stereotype.Service;

import lombok.extern.log4j.Log4j2;

@Log4j2
@Service
public class NetworkUtil {

	public Map<String, String> getSystemIpMap() {

		Map<String, String> ipMap = new LinkedHashMap<>();

		try {
			Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();

			while (interfaces.hasMoreElements()) {
				NetworkInterface ni = interfaces.nextElement();

				// Skip down or loopback interfaces
				if (!ni.isUp() || ni.isLoopback()) {
					continue;
				}

				Enumeration<InetAddress> addresses = ni.getInetAddresses();

				while (addresses.hasMoreElements()) {
					InetAddress addr = addresses.nextElement();

					// Skip IPv6 if you don't want them
					if (addr instanceof Inet6Address) {
						continue;
					}

					ipMap.put(ni.getDisplayName(), addr.getHostAddress());
				}
			}

		} catch (Exception e) {
			log.warn("Failed to enumerate network interfaces", e);
		}

		return ipMap;
	}

}
