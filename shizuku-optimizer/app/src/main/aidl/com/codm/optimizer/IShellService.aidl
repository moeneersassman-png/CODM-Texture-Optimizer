package com.codm.optimizer;
interface IShellService {
    String getSize();
    String setSize(int width, int height);
    String resetSize();
    void destroy() = 16777114;
}
