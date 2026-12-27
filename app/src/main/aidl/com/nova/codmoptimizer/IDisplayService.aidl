package com.nova.codmoptimizer;
interface IDisplayService {
    String getSize();
    String setSize(int width, int height);
    String resetSize();
    String manageBackgroundApps(in String[] packageNames, boolean restrict);
    String getAudioDiagnostics();
}