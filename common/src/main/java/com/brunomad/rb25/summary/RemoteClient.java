package com.brunomad.rb25.summary;

import java.io.Closeable;
import java.util.Map;

public interface RemoteClient extends Closeable {
	String sendGet(Map<String, String> params) throws Exception;
	void close();

}
