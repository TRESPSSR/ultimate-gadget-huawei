/*  Copyright (C) 2024 Damien Gaignon, Martin.JM

    This file is part of Gadgetbridge.

    Gadgetbridge is free software: you can redistribute it and/or modify
    it under the terms of the GNU Affero General Public License as published
    by the Free Software Foundation, either version 3 of the License, or
    (at your option) any later version.

    Gadgetbridge is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU Affero General Public License for more details.

    You should have received a copy of the GNU Affero General Public License
    along with this program.  If not, see <https://www.gnu.org/licenses/>. */
package nodomain.freeyourgadget.gadgetbridge.service.devices.huawei.requests;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

import nodomain.freeyourgadget.gadgetbridge.devices.huawei.HuaweiPacket;
import nodomain.freeyourgadget.gadgetbridge.devices.huawei.packets.DeviceConfig;
import nodomain.freeyourgadget.gadgetbridge.model.GenericItem;
import nodomain.freeyourgadget.gadgetbridge.service.devices.huawei.HuaweiSupportProvider;

public class GetProductInformationRequest extends Request {
    private static final Logger LOG = LoggerFactory.getLogger(GetProductInformationRequest.class);

    public GetProductInformationRequest(HuaweiSupportProvider support) {
        super(support);
        this.serviceId = DeviceConfig.id;
        this.commandId = DeviceConfig.ProductInfo.id;
    }

    @Override
    protected List<byte[]> createRequest() throws RequestCreationException {
        try {
            return new DeviceConfig.ProductInfo.Request(paramsProvider, supportProvider.getHuaweiType()).serialize();
        } catch (HuaweiPacket.CryptoException e) {
            throw new RequestCreationException(e);
        }
    }

    @Override
    protected void processResponse() throws ResponseParseException {
        LOG.debug("handle Product Information");

        if (!(receivedPacket instanceof DeviceConfig.ProductInfo.Response))
            throw new ResponseTypeMismatchException(receivedPacket, DeviceConfig.ProductInfo.Response.class);

        DeviceConfig.ProductInfo.Response resp = (DeviceConfig.ProductInfo.Response) receivedPacket;
        getDevice().setFirmwareVersion(resp.softwareVersion);
        getDevice().setFirmwareVersion2(resp.hardwareVersion);
        getDevice().setModel(resp.productModel);

        getDevice().addDeviceInfo(new GenericItem("NAME: ", resp.deviceName));
        getDevice().addDeviceInfo(new GenericItem("PKG: ", resp.packageName));
        getDevice().addDeviceInfo(new GenericItem("SN: ", resp.serialNumber));
        getDevice().addDeviceInfo(new GenericItem("RC: ", String.valueOf(resp.regionCode)));

        supportProvider.getDeviceState().setOtaSoftwareVersion(resp.softwareVersion);
        supportProvider.getDeviceState().setOtaSignatureLength(resp.otaSignatureLength);
        supportProvider.getDeviceState().setProductIdentity(
                resp.serialNumber,
                resp.productModel,
                resp.softwareVersion,
                resp.hardwareVersion,
                resp.packageName
        );
   }
}
