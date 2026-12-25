package com.commerce.dataagent.integration.storage;

import java.io.IOException;

/** 图片文件边界：业务层只使用服务端生成的 objectKey，不接触宿主机路径。 */
public interface ImageStorage {

    /** 先写同目录临时文件，验证与落库完成后再原子提升为正式文件。 */
    void writeTemporary(String objectKey, byte[] data) throws IOException;

    void promote(String objectKey) throws IOException;

    byte[] read(String objectKey) throws IOException;

    void delete(String objectKey) throws IOException;

    boolean exists(String objectKey);
}
