package com.utm.telemetrygw.connectivity.application;

import com.utm.telemetrygw.connectivity.api.viewmodel.certificate.CaCertificateVm;
import com.utm.telemetrygw.connectivity.api.viewmodel.certificate.DeviceCertificateBundleVm;
import com.utm.telemetrygw.connectivity.api.viewmodel.certificate.DeviceCertificateVm;

public interface CertificateService {

    CaCertificateVm getCaCertificate();

    DeviceCertificateBundleVm issueDeviceCertificate(String deviceIdOrKey);

    DeviceCertificateVm getDeviceCertificate(String deviceIdOrKey);

    DeviceCertificateVm revokeDeviceCertificate(String deviceIdOrKey, String reason);
}
