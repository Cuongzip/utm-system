package com.utm.connectivity.application;

import com.utm.connectivity.api.viewmodel.certificate.CaCertificateVm;
import com.utm.connectivity.api.viewmodel.certificate.DeviceCertificateBundleVm;
import com.utm.connectivity.api.viewmodel.certificate.DeviceCertificateVm;

public interface CertificateService {

    CaCertificateVm getCaCertificate();

    DeviceCertificateBundleVm issueDeviceCertificate(String deviceIdOrKey);

    DeviceCertificateVm getDeviceCertificate(String deviceIdOrKey);

    DeviceCertificateVm revokeDeviceCertificate(String deviceIdOrKey, String reason);
}
