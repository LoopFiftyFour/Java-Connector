package com.loop54.user;

import com.loop54.Utils;
import com.loop54.exceptions.Loop54ArgumentException;
import org.jspecify.annotations.Nullable;

import java.time.LocalDateTime;

/**
 * Represents data about the end-user. Used by the search engine to personalize the shopping experience.
 * Use this class to override the default behaviour of the library. For instance if you want a custom
 * UserId based on a logged-in user.
 */
public class UserMetaData {
    public UserMetaData() { }

    /**
     * The unique id of the user. Could be used for overriding the default, random, cookie-stored identifier.
     * @param userId unique identifier of the current end-user. Used to connect behaviour.
     */
    public UserMetaData(final String userId) {
        if (userId == null) {
			throw new IllegalArgumentException("User id was null");
        }

        this.userId = userId;
    }

    /**
     * An unique identifier of the end-user. DO NOT set this to a placeholder string. If it's not set it'll be automatically
     * set to a random GUID when making the request and a cookie will be stored to the IRemoteClientInfo provided in the
     * request so that we may identify the user later.
	 *
	 * @deprecated Use {@link #getUserId()} / {@link #setUserId(String)}. Will become private in a future version.
     */
	@Deprecated(since = "6.1.0")
    public String userId;

    /**
     * Ip address of the end-user. If not set it will later be set to the IP address provided by the IRemoteClientInfo.
	 *
	 * @deprecated Use {@link #getIpAddress()} / {@link #setIpAddress(String)}. Will become private in a future version.
     */
	@Deprecated(since = "6.1.0")
    public String ipAddress;

    /**
     * User-Agent header from the end-user. If not set it will later be set to the User-Agent provided by the IRemoteClientInfo.
	 *
	 * @deprecated Use {@link #getUserAgent()} / {@link #setUserAgent(String)}. Will become private in a future version.
     */
	@Deprecated(since = "6.1.0")
    public String userAgent;

    /**
     * The Referer(sic) header from the end-user. If not set it will later be set to the Referer provided by the IRemoteClientInfo.
	 *
	 * @deprecated Use {@link #getReferer()} / {@link #setReferer(String)}. Will become private in a future version.
     */
	@Deprecated(since = "6.1.0")
    public String referer;

    /** Device of the end-user. If not set, it can be inferred from the user-agent. */
	@Nullable
    private UserDevice userDevice;

    private static boolean isNullOrEmpty(String s) {
        return s == null || s.isEmpty();
    }

    public void setFromClientInfo(final IRemoteClientInfo clientInfo) {
        if (isNullOrEmpty(userId)) {
			setUserId(getOrAddUserIdCookie(clientInfo));
        }

        assertUserIdNotNull();

        if (isNullOrEmpty(ipAddress)) {
			setIpAddress(getRealIp(clientInfo));
        }

        if (isNullOrEmpty(userAgent)) {
			setUserAgent(clientInfo.getUserAgent());
        }

        if (isNullOrEmpty(referer)) {
			setReferer(clientInfo.getReferrer());
        }
    }

	public void setUserDevice(final @Nullable UserDevice userDevice) {
		this.userDevice = userDevice;
	}

	@Nullable
	public UserDevice getUserDevice() {
		return userDevice;
	}

	/**
	 * An unique identifier of the end-user. DO NOT set this to a placeholder string. If it's not set it'll be automatically
	 * set to a random GUID when making the request and a cookie will be stored to the IRemoteClientInfo provided in the
	 * request so that we may identify the user later.
	 */
	public void setUserId(final String userId) {
		this.userId = userId;
	}

	public String getUserId() {
		return userId;
	}

	/** Ip address of the end-user. If not set it will later be set to the IP address provided by the IRemoteClientInfo. */
	public void setIpAddress(final String ipAddress) {
		this.ipAddress = ipAddress;
	}

	public String getIpAddress() {
		return ipAddress;
	}

	/** User-Agent header from the end-user. If not set it will later be set to the User-Agent provided by the IRemoteClientInfo. */
	public void setUserAgent(final String userAgent) {
		this.userAgent = userAgent;
	}

	public String getUserAgent() {
		return userAgent;
	}

	/** The Referer(sic) header from the end-user. If not set it will later be set to the Referer provided by the IRemoteClientInfo. */
	public void setReferer(final String referer) {
		this.referer = referer;
	}

	public String getReferer() {
		return referer;
	}

    private void assertUserIdNotNull() {
        if (isNullOrEmpty(userId)) {
			throw new Loop54ArgumentException("UserId is null or empty. Make sure you've implemented the " + IRemoteClientInfo.class.getSimpleName() +
					" interface properly so that the cookie setting and getting works.");
        }
    }

    private String getOrAddUserIdCookie(final IRemoteClientInfo cookieAccessor) {
        String cookieValue = cookieAccessor.getCookie(USER_ID_COOKIE_KEY);

        if (isNullOrEmpty(cookieValue)) {
            final String newUserId = Utils.generateUserId();
            cookieAccessor.setCookie(USER_ID_COOKIE_KEY, newUserId, LocalDateTime.now().plusYears(1));
            cookieValue = cookieAccessor.getCookie(USER_ID_COOKIE_KEY);

            if (!newUserId.equals(cookieValue)) {
				throw new Loop54ArgumentException("The cookie with the name '" + USER_ID_COOKIE_KEY + "' (Value: '" + cookieValue + "') does not match the newly " +
						"generated userId '" + newUserId + "'. Make sure you've implemented the " + IRemoteClientInfo.class.getSimpleName() + " interface " +
						"properly so that the cookie setting and getting works.");
            }
        }

        return cookieValue;
    }

    public static final String USER_ID_COOKIE_KEY = "Loop54User";
    public static final String PROXY_IP_HEADER_NAME = "X-Forwarded-For";

    private String getRealIp(final IRemoteClientInfo clientInfo) {
        //behind proxy?
        final String forwarded = clientInfo.getRequestHeader(PROXY_IP_HEADER_NAME);

        return isNullOrEmpty(forwarded) ? clientInfo.getRemoteIp() : forwarded;
    }
}
