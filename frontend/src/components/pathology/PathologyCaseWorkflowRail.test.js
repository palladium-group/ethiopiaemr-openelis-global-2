import React from "react";
import { act, fireEvent, render, screen } from "@testing-library/react";
import "@testing-library/jest-dom";
import { IntlProvider } from "react-intl";
import PathologyCaseWorkflowRail from "./PathologyCaseWorkflowRail";
import messages from "../../languages/en.json";

jest.mock("../utils/Utils", () => ({
  getFromOpenElisServer: jest.fn(),
  postToOpenElisServerFullResponse: jest.fn(),
}));

const { postToOpenElisServerFullResponse } = require("../utils/Utils");

const renderRail = (info) =>
  render(
    <IntlProvider locale="en" messages={messages}>
      <PathologyCaseWorkflowRail
        pathologySampleId={7}
        pathologySampleInfo={info}
        onCaseUpdated={() => {}}
      />
    </IntlProvider>,
  );

describe("PathologyCaseWorkflowRail payment hold", () => {
  beforeEach(() => {
    jest.clearAllMocks();
  });

  test("shows the payment hold instead of Grossing while awaiting payment", () => {
    renderRail({
      status: "AWAITING_PAYMENT",
      paymentStatus: "PENDING",
      labNumber: "26-000123",
    });

    expect(
      screen.getByText("OpenMRS payment status: Pending"),
    ).toBeInTheDocument();
    expect(screen.queryByText("Macroscopic description")).toBeNull();
    expect(postToOpenElisServerFullResponse).not.toHaveBeenCalled();

    fireEvent.click(screen.getByRole("button", { name: "Check payment" }));
    expect(postToOpenElisServerFullResponse).toHaveBeenCalledWith(
      "/rest/pathology/caseView/7/checkPayment",
      "{}",
      expect.any(Function),
    );
  });

  test("re-checks payment when a held case is opened", () => {
    renderRail({ status: "AWAITING_PAYMENT", labNumber: "26-000123" });

    expect(postToOpenElisServerFullResponse).toHaveBeenCalledWith(
      "/rest/pathology/caseView/7/checkPayment",
      "{}",
      expect.any(Function),
    );
    expect(screen.getByText("Checking payment status…")).toBeInTheDocument();
  });

  test("shows no payment hold for a case in Grossing", () => {
    renderRail({ status: "GROSSING", labNumber: "26-000123" });

    expect(screen.queryByRole("button", { name: "Check payment" })).toBeNull();
    expect(postToOpenElisServerFullResponse).not.toHaveBeenCalled();
  });
});

describe("PathologyCaseWorkflowRail special stain billing", () => {
  const caseWith = (order) => ({
    status: "ADDITIONAL_REQUEST",
    labNumber: "26-000123",
    requests: [{ id: "PAS", value: "PAS", status: "OPENED" }],
    specialStainOrders: [{ id: 5, stainName: "PAS", status: "SENT", ...order }],
  });

  beforeEach(() => {
    jest.clearAllMocks();
  });

  test("holds an unpaid stain, re-checks payment and allows cancelling", () => {
    postToOpenElisServerFullResponse.mockImplementation((url, body, callback) =>
      callback({
        ok: false,
        json: () => Promise.resolve({ code: "NOT_PAID" }),
      }),
    );
    renderRail(caseWith({ paymentStatus: "PENDING" }));

    expect(postToOpenElisServerFullResponse).toHaveBeenCalledWith(
      "/rest/pathology/caseView/7/specialStains/checkPayment",
      "{}",
      expect.any(Function),
    );
    expect(screen.getByText("PAS: payment Pending")).toBeInTheDocument();
    expect(
      screen.getByRole("button", { name: "Start special stain" }),
    ).toBeDisabled();

    fireEvent.click(screen.getByRole("button", { name: "Cancel stain" }));
    expect(postToOpenElisServerFullResponse).toHaveBeenLastCalledWith(
      "/rest/pathology/caseView/7/specialStains/5/cancel",
      "{}",
      expect.any(Function),
    );
  });

  test("shows why OpenMRS refused the order and offers to send it again", () => {
    renderRail(
      caseWith({ status: "FAILED", failureReason: "No payment method" }),
    );

    expect(
      screen.getByText("PAS: not billed in OpenMRS (No payment method)"),
    ).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Send again" })).toBeVisible();
  });

  test("a paid stain can start", () => {
    renderRail(caseWith({ paymentStatus: "PAID" }));

    expect(
      screen.getByRole("button", { name: "Start special stain" }),
    ).toBeEnabled();
    expect(screen.queryByRole("button", { name: "Cancel stain" })).toBeNull();
    expect(postToOpenElisServerFullResponse).not.toHaveBeenCalled();
  });

  describe("a stain whose payment is not known yet", () => {
    const stainPaymentChecks = () =>
      postToOpenElisServerFullResponse.mock.calls.filter(
        ([url]) =>
          url === "/rest/pathology/caseView/7/specialStains/checkPayment",
      ).length;

    const advance = async (ms) => {
      await act(async () => {
        jest.advanceTimersByTime(ms);
      });
    };

    beforeEach(() => {
      jest.useFakeTimers();
      postToOpenElisServerFullResponse.mockImplementation(
        (url, body, callback) =>
          callback({ ok: true, json: () => Promise.resolve({}) }),
      );
    });

    afterEach(() => {
      jest.useRealTimers();
    });

    test("is checked again every 5 seconds, at most 6 more times", async () => {
      renderRail(caseWith({ paymentStatus: null }));
      expect(stainPaymentChecks()).toBe(1);

      await advance(4999);
      expect(stainPaymentChecks()).toBe(1);
      await advance(1);
      expect(stainPaymentChecks()).toBe(2);

      for (let i = 0; i < 10; i++) {
        await advance(5000);
      }
      expect(stainPaymentChecks()).toBe(7);
    });

    test("an UNKNOWN status is checked again too", async () => {
      renderRail(caseWith({ paymentStatus: "UNKNOWN" }));

      await advance(5000);
      expect(stainPaymentChecks()).toBe(2);
    });

    test("stops once the status is known", async () => {
      const { rerender } = renderRail(caseWith({ paymentStatus: null }));
      await advance(5000);
      expect(stainPaymentChecks()).toBe(2);

      rerender(
        <IntlProvider locale="en" messages={messages}>
          <PathologyCaseWorkflowRail
            pathologySampleId={7}
            pathologySampleInfo={caseWith({ paymentStatus: "PENDING" })}
            onCaseUpdated={() => {}}
          />
        </IntlProvider>,
      );
      await advance(30000);
      expect(stainPaymentChecks()).toBe(2);
    });

    test("a known unpaid status is not polled", async () => {
      renderRail(caseWith({ paymentStatus: "PENDING" }));

      await advance(30000);
      expect(stainPaymentChecks()).toBe(1);
    });
  });
});
