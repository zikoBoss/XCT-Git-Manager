package com.xct.gitmanager;

import java.io.OutputStream;


interface HttpBody {
    long length();
    void write(OutputStream out) throws Exception;
}
