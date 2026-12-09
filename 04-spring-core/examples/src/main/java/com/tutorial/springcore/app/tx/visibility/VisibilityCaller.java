package com.tutorial.springcore.app.tx.visibility;

import org.springframework.stereotype.Component;

/** Bean thứ hai cùng package, để gọi method package-private của {@link MethodVisibilityService} QUA PROXY. */
@Component
public class VisibilityCaller {
    private final MethodVisibilityService service;

    public VisibilityCaller(MethodVisibilityService service) { this.service = service; }

    public boolean callPackagePrivate() { return service.packagePrivateTx(); }
}
